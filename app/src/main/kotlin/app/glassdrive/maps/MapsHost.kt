package app.glassdrive.maps

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.net.Uri
import android.os.IBinder
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import kotlin.concurrent.thread

/**
 * Phone apps on GlassDrive-owned virtual displays (Google Maps, Spotify, any app that refuses to
 * be hosted otherwise). Shizuku (shell rights) starts the app on its display and injects the car's
 * touches into it. One display per package, sized like the car pane that shows it.
 */
object MapsHost {
    const val MAPS = "com.google.android.apps.maps"
    private const val REQUEST = 4711

    private val displays = HashMap<String, VirtualDisplay>()
    private val started = HashSet<String>()
    private val detached = HashSet<String>()
    private val recoveryAttempts = HashMap<String, Int>()
    private val directActivities = mapOf(
        "com.whatsapp" to "com.whatsapp/.home.ui.HomeActivity",
        MAPS to "$MAPS/com.google.android.maps.MapsActivity",
    )
    private var inputManager: Any? = null
    private var inject: java.lang.reflect.Method? = null
    private var log: (String) -> Unit = {}

    val available get() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    val permitted get() = available && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun mapsInstalled(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(MAPS, 0) }.isSuccess

    fun requestPermission() { if (available && !permitted) runCatching { Shizuku.requestPermission(REQUEST) } }

    private var awakeHeld = false
    private var savedScreensaver: String? = null

    /**
     * Keep projected apps (Melo, Spotify, Maps) alive when the phone screen turns off. Without this
     * the virtual display follows the phone into sleep and the system paints the screensaver (Dream)
     * where the app should be. We disable the screensaver and pin the device "stay on" for the
     * session, both restored in [restorePower]. Needs Shizuku shell rights.
     */
    private fun keepAwake() {
        if (awakeHeld || !permitted) return
        awakeHeld = true
        shell("settings get secure screensaver_enabled") { out ->
            savedScreensaver = out.trim().lines().lastOrNull()?.takeIf { it == "0" || it == "1" }
            // 0 = off: no Dream can replace the app display while the phone screen is off
            shell("settings put secure screensaver_enabled 0")
            // keep the device awake on any power source so the virtual displays stay on
            shell("svc power stayon true")
        }
    }

    private fun restorePower() {
        if (!awakeHeld) return
        awakeHeld = false
        shell("svc power stayon false")
        shell("settings put secure screensaver_enabled ${savedScreensaver ?: "1"}")
    }

    /**
     * Undo [keepAwake] unconditionally after a crash mid-drive left the screensaver disabled and the
     * device pinned on. Called on service start; safe when nothing was changed. Needs [log] set and
     * Shizuku permission, so the service passes them in.
     */
    fun restorePowerOnStart(log: (String) -> Unit) {
        this.log = log
        if (!permitted) return
        shell("svc power stayon false")
        shell("settings put secure screensaver_enabled 1")
    }

    /** A car view for [pkg] got a surface: show that app's display on it (create + launch once). */
    fun attach(ctx: Context, pkg: String, surface: Surface, w: Int, h: Int, dpi: Int, log: (String) -> Unit): Boolean {
        this.log = log
        log("Shizuku: available=$available permitted=$permitted uid=${runCatching { Shizuku.getUid() }.getOrDefault(-1)}")
        if (!permitted) return false
        keepAwake()
        val d = displays[pkg]
        if (d == null) {
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            val vd = ctx.getSystemService(DisplayManager::class.java).createVirtualDisplay("GlassDrive $pkg", w, h, dpi, surface, flags)
            displays[pkg] = vd
            log("app display ${vd.display.displayId} for $pkg ${w}x$h flags=0x${flags.toString(16)}")
            setLocalIme(vd.display.displayId)
        } else {
            d.resize(w, h, dpi); d.surface = surface
        }
        if (started.add(pkg)) launch(ctx, pkg, null) else if (detached.remove(pkg)) ensureRunning(ctx, pkg)
        return true
    }

    fun detach(pkg: String) { displays[pkg]?.surface = null; detached.add(pkg) }

    /** Starts [pkg] on its car display; Maps with [dest] goes straight into navigation. */
    fun launch(ctx: Context, pkg: String, dest: String?) {
        val id = displays[pkg]?.display?.displayId ?: return
        val target = targetFor(ctx, pkg, dest) ?: return
        // CLEAR_TASK recreates stale tasks that remain paused after the phone screen/dream changes.
        shell("am force-stop $pkg; am start --display $id -f 0x10008000 $target")
    }

    /** Same launch from our own uid, which owns the (private) display; shell rights are only a fallback. */
    fun launchLocal(ctx: Context, pkg: String, dest: String? = null) {
        val id = displays[pkg]?.display?.displayId ?: return
        val intent = when {
            dest != null -> Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest))).setPackage(pkg)
            pkg in directActivities -> Intent().setComponent(ComponentName.unflattenFromString(directActivities[pkg]!!)!!)
            else -> ctx.packageManager.getLaunchIntentForPackage(pkg)
        }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) ?: return
        runCatching { ctx.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle()) }
            .onFailure {
                log("app launch local $pkg: $it")
                launch(ctx, pkg, dest) // shell: bypasses the background-activity-start limit
            }
    }

    fun relaunch(ctx: Context, pkg: String) {
        started.add(pkg)
        launch(ctx, pkg, null)
    }

    fun ensureRunning(ctx: Context, pkg: String) {
        val id = displays[pkg]?.display?.displayId ?: return
        // Screen-off can make a virtual display OFF without removing its task. Recover once, then stop.
        shell("dumpsys activity activities | awk -v d=\"Display #$id \" 'index(\$0,d)==1{f=1;next} f&&/^Display #/{f=0} f&&/$pkg/{ok=1} END{exit !ok}' && echo alive || echo down") { out ->
            if (out.trim() != "down") { recoveryAttempts[pkg] = 0; return@shell }
            val attempt = (recoveryAttempts[pkg] ?: 0) + 1
            recoveryAttempts[pkg] = attempt
            log("app recovery: pkg=$pkg display=$id task=missing attempt=$attempt")
            if (attempt <= 1) launchLocal(ctx, pkg) else log("app recovery stopped: pkg=$pkg display=$id reason=bounded")
        }
    }

    private fun targetFor(ctx: Context, pkg: String, dest: String?): String? = when {
        dest != null -> "-a android.intent.action.VIEW -d '${"google.navigation:q=" + Uri.encode(dest)}' $pkg"
        pkg in directActivities -> "-n ${directActivities[pkg]}"
        else -> ctx.packageManager.getLaunchIntentForPackage(pkg)?.component?.let { "-n ${it.flattenToShortString()}" }
    }

    fun navigate(ctx: Context, dest: String) = launch(ctx, MAPS, dest)

    fun release() { restorePower(); displays.values.forEach { it.release() }; displays.clear(); started.clear(); recoveryAttempts.clear() }

    /** Runs a shell command with Shizuku's shell rights (newProcess is hidden in API 13, still there). */
    fun shell(cmd: String, onDone: (String) -> Unit = {}) = thread(name = "app-shell") {
        runCatching {
            val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
            p.waitFor()
            log("shell: $cmd -> ${out.trim().lines().lastOrNull() ?: ""}")
            onDone(out)
        }.onFailure { log("shell failed: $it") }
    }

    /** Re-targets a touch from the car view to [pkg]'s display and injects it with shell rights. */
    fun back(pkg: String, onExit: () -> Unit = {}) {
        val id = displays[pkg]?.display?.displayId ?: return onExit()
        log("app back: pkg=$pkg display=$id")
        shell("input keyevent --display $id 4; sleep 0.2; dumpsys activity activities | awk -v d=\"Display #$id \" 'index(\$0,d)==1{f=1;next} f&&/^Display #/{f=0} f&&/$pkg/{ok=1} END{if(ok) print \"alive\"; else print \"down\"}'") { out ->
            if (out.trim() == "down") android.os.Handler(android.os.Looper.getMainLooper()).post(onExit)
        }
    }

    fun touch(pkg: String, e: MotionEvent) {
        val id = displays[pkg]?.display?.displayId ?: return
        runCatching {
            val im = inputManager ?: run {
                HiddenApiBypass.addHiddenApiExemptions("")
                val binder: IBinder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("input"))
                val stub = Class.forName("android.hardware.input.IInputManager\$Stub")
                stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder).also { inputManager = it }
            }
            val m = inject ?: im.javaClass.getMethod("injectInputEvent", android.view.InputEvent::class.java, Int::class.javaPrimitiveType).also { inject = it }
            val ev = MotionEvent.obtain(e)
            ev.source = InputDevice.SOURCE_TOUCHSCREEN
            MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType).invoke(ev, id)
            m.invoke(im, ev, 0) // async
            ev.recycle()
        }.onFailure { log("app touch: $it") }
    }

    /** Route soft keyboard (IME) to the car virtual display instead of the phone screen. */
    private fun setLocalIme(displayId: Int) = runCatching {
        HiddenApiBypass.addHiddenApiExemptions("")
        val wb = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("window"))
        val wm = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, wb)
        wm.javaClass.getMethod("setDisplayImePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).invoke(wm, displayId, 0)
    }.onFailure { log("ime policy: $it") }
}
