package app.glassdrive.maps

import android.content.Context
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
    private var inputManager: Any? = null
    private var inject: java.lang.reflect.Method? = null
    private var log: (String) -> Unit = {}

    val available get() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    val permitted get() = available && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun mapsInstalled(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(MAPS, 0) }.isSuccess

    fun requestPermission() { if (available && !permitted) runCatching { Shizuku.requestPermission(REQUEST) } }

    /** A car view for [pkg] got a surface: show that app's display on it (create + launch once). */
    fun attach(ctx: Context, pkg: String, surface: Surface, w: Int, h: Int, dpi: Int, log: (String) -> Unit): Boolean {
        this.log = log
        if (!permitted) return false
        // Phone apps lay out 1.5x larger (Spotify at 160 dpi shows tiny controls or "rotate your device");
        // their 48 dp targets become 72 car px. Maps keeps 1x so the map shows more area.
        val useDpi = if (pkg == MAPS) dpi else dpi * 3 / 2
        val d = displays[pkg]
        if (d == null) {
            val vd = ctx.getSystemService(DisplayManager::class.java).createVirtualDisplay("GlassDrive $pkg", w, h, useDpi, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            displays[pkg] = vd
            log("app display ${vd.display.displayId} for $pkg ${w}x$h at dpi $useDpi")
        } else {
            d.resize(w, h, useDpi); d.surface = surface
        }
        if (started.add(pkg)) launch(ctx, pkg, if (pkg == MAPS) pendingNav.also { pendingNav = null } else null)
        return true
    }

    fun detach(pkg: String) { displays[pkg]?.surface = null }

    /** Starts [pkg] on its car display; Maps with [dest] goes straight into navigation. */
    fun launch(ctx: Context, pkg: String, dest: String?) {
        val id = displays[pkg]?.display?.displayId ?: return
        val target = when {
            dest != null -> "-a android.intent.action.VIEW -d '${"google.navigation:q=" + Uri.encode(dest)}' $pkg"
            pkg == MAPS -> "-n $MAPS/com.google.android.maps.MapsActivity"
            else -> ctx.packageManager.getLaunchIntentForPackage(pkg)?.component?.let { "-n ${it.flattenToShortString()}" } ?: return
        }
        // A task already running on the phone swallows the start ("delivered to top-most instance");
        // move it onto the car display first. Fails harmlessly when it is already there or not running.
        // Trampoline launchers (Teams) open their real activity on the phone: move again after the start.
        val move = "t=\$(am stack list | grep -m1 ' $pkg/' | sed -E 's/.*taskId=([0-9]+).*/\\1/'); " +
            "[ -n \"\$t\" ] && am display move-stack \$t $id >/dev/null 2>&1"
        shell("$move; am start --display $id $target; sleep 2; $move; true")
    }

    /** Destination asked for before Maps had a car display; started with it once the display exists. */
    var pendingNav: String? = null
        private set

    fun navigate(ctx: Context, dest: String) { if (displays[MAPS] == null) pendingNav = dest else launch(ctx, MAPS, dest) }

    fun release() { displays.values.forEach { it.release() }; displays.clear(); started.clear() }

    /** Runs a shell command with Shizuku's shell rights (newProcess is hidden in API 13, still there). */
    fun shell(cmd: String) = thread(name = "app-shell") {
        runCatching {
            val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
            p.waitFor()
            log("shell: $cmd -> ${out.trim().lines().lastOrNull() ?: ""}")
        }.onFailure { log("shell failed: $it") }
    }

    /** Re-targets a touch from the car view to [pkg]'s display and injects it with shell rights. */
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
            val ok = m.invoke(im, ev, 0) // async
            if (e.actionMasked != MotionEvent.ACTION_MOVE) log("app touch $pkg d$id ${e.actionMasked} ${e.x.toInt()},${e.y.toInt()} -> $ok")
            ev.recycle()
        }.onFailure { log("app touch: $it") }
    }
}
