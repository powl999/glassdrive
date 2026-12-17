package app.glassdrive.maps

import app.glassdrive.link.StreamService
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.net.Uri
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import kotlin.concurrent.thread

/**
 * Flags for [createAppDisplay]. A private display gets FLAG_NEVER_BLANK, so the display service
 * leaves it on when the phone sleeps and WM never sleeps its apps; a PUBLIC display is switched OFF
 * with the phone and every app on it is stopped. VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP undoes that
 * (measured on a Nothing Phone 3a Pro, Android 17: the display follows the phone into DOZE and OFF).
 * That matters because VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED needs it: without that flag the keyguard
 * also "shows" on our display, so while the phone is locked the apps keep running but are not drawn.
 * TRUSTED (hidden, API 34+) is what lets shell launch other apps on the display; only shell may ask
 * for it. DESTROY_CONTENT_ON_REMOVAL ends the apps instead of moving them to the phone screen once
 * the display goes away.
 */
internal fun displayFlags(shellOwned: Boolean): Int = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or (1 shl 8) or (if (shellOwned) 1 shl 10 else 0)

/**
 * Hosts a foreign app (Google Maps by default) on its own trusted virtual display via Shizuku, so
 * it can be composited into the car screen like Android Auto does. Ported from v1 (`MapsHost`, the
 * M6 build that ran Maps with navigation and touch). Paul approved Shizuku on 16.12 ("shizuku nutzen
 * ist voll ok"); both libs are in the offline cache, so `--offline` builds stay green. Without a
 * running Shizuku the car UI simply shows a hint instead of the map (see MapsView/MapsPage).
 */
object MapsHost {
    const val MAPS = "com.google.android.apps.maps"
    const val CLAUDE = "com.anthropic.claude"
    private const val REQUEST = 4711
    private const val WATCHDOG_MS = 10_000L

    private val main = Handler(Looper.getMainLooper())
    private val watchdogs = HashMap<String, Runnable>()
    private val lastRecovery = HashMap<String, Long>()
    private val lastLaunch = HashMap<String, Long>()

    private val displays = HashMap<String, VirtualDisplay>()
    private val started = HashSet<String>()
    private val detached = HashSet<String>()
    private val recoveryAttempts = HashMap<String, Int>()

    private var virtualDevice: Any? = null
    private var assocId: Int? = null
    private val directActivities = mapOf(
        MAPS to "$MAPS/com.google.android.maps.MapsActivity",
    )
    private var inputManager: Any? = null
    private var inject: java.lang.reflect.Method? = null
    private var log: (String) -> Unit = {}

    val available get() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    val permitted get() = available && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun mapsInstalled(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(MAPS, 0) }.isSuccess

    fun requestPermission() { if (available && !permitted) runCatching { Shizuku.requestPermission(REQUEST) } }

    private var binderWait: Shizuku.OnBinderReceivedListener? = null

    /**
     * Shizuku hands its binder only to apps whose uid starts after its server (tested 17.12.: a second
     * process of ours does not count). After a phone reboot Shizuku is started by hand while GlassDrive
     * already runs, so: restart our whole app once - an exact alarm brings the stream back ~2 s later,
     * the radio reconnects by itself.
     */
    fun restartForBinder(ctx: Context) {
        log("no Shizuku binder: restarting GlassDrive to get it")
        val app = ctx.applicationContext
        val pi = android.app.PendingIntent.getForegroundService(app, 47,
            android.content.Intent(app, StreamService::class.java)
                .putExtra(StreamService.EXTRA_REASON, "shizuku restart"),
            android.app.PendingIntent.FLAG_IMMUTABLE)
        val am = app.getSystemService(android.app.AlarmManager::class.java)
        runCatching { am.setExactAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 2_000, pi) }
            .onFailure { log("restart alarm failed: $it"); return }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 300)
    }

    /** No binder yet: [then] runs once it arrives (Shizuku started or permission granted later). */
    fun askBinder(ctx: Context, then: () -> Unit) {
        if (available) { then(); return }
        binderWait?.let { runCatching { Shizuku.removeBinderReceivedListener(it) } }
        val l = object : Shizuku.OnBinderReceivedListener {
            override fun onBinderReceived() {
                runCatching { Shizuku.removeBinderReceivedListener(this) }
                if (binderWait === this) binderWait = null
                then()
            }
        }
        binderWait = l
        Shizuku.addBinderReceivedListener(l)
    }

    /**
     * Virtual display for [pkg]'s app, created through Shizuku with the shell identity: only shell
     * may create a TRUSTED display, and only on a trusted one may shell launch other apps. Shell
     * owns it, so our own windows may not go there ([app.glassdrive.screen.DisplayHost] makes its
     * own); see [displayFlags] for why it survives the phone sleeping.
     */
    fun createAppDisplay(ctx: Context, name: String, w: Int, h: Int, dpi: Int, surface: Surface): VirtualDisplay {
        val cfg = android.hardware.display.VirtualDisplayConfig.Builder(name, w, h, dpi)
            .setSurface(surface)
            .setFlags(displayFlags(true))
            .build()
        fun tryCreate(vd: Any): VirtualDisplay? = runCatching {
            // The server creates the display for the (shell-owned) virtual device, then the client
            // looks it up through DisplayManagerGlobal with OUR uid; a shell-owned private display is
            // invisible to us, so the lookup failed ("Could not obtain display info for newly created
            // virtual display", 17.12. on the A059P) and the display was released again. During the
            // call the process-wide DisplayManagerGlobal therefore talks to the display service as shell.
            val d = asShellDisplayGlobal {
                vd.javaClass.getMethod(
                    "createVirtualDisplay",
                    android.hardware.display.VirtualDisplayConfig::class.java,
                    java.util.concurrent.Executor::class.java,
                    VirtualDisplay.Callback::class.java,
                ).invoke(vd, cfg, java.util.concurrent.Executor { it.run() }, null) as? VirtualDisplay
            }
            if (d == null) log("virtual device display: none returned")
            d
        }.onFailure { t -> log("virtual device display fallback: ${t.cause ?: t}") }.getOrNull()

        ensureVirtualDevice(ctx, wrapBinder = true)?.let { tryCreate(it) }?.let { log("virtual device display ${it.display.displayId} (stays on while locked)"); return it }
        runCatching { (virtualDevice as? AutoCloseable)?.close() }; virtualDevice = null
        ensureVirtualDevice(ctx, wrapBinder = false)?.let { tryCreate(it) }?.let { log("virtual device display ${it.display.displayId} (stays on while locked)"); return it }
        runCatching { (virtualDevice as? AutoCloseable)?.close() }; virtualDevice = null
        // Plain private display: runs with the phone asleep, but the keyguard covers it while the phone
        // is locked (black map). Tried on 17.12.: OWN_DISPLAY_GROUP + ALWAYS_UNLOCKED instead gives a
        // display that starts OFF and follows the phone's power; waking it wakes the phone screen too.
        // So that is not used.
        log("plain display (map is black while the phone is locked)")
        return shellDisplayManager(ctx).createVirtualDisplay(name, w, h, dpi, surface, displayFlags(true))
    }

    /**
     * Creates a Companion-backed VirtualDevice with LOCK_STATE_ALWAYS_UNLOCKED (1) so app displays
     * stay ON and unlocked even when the phone screen is off and keyguard is locked (like Android Auto).
     */
    private fun ensureVirtualDevice(ctx: Context, wrapBinder: Boolean = false): Any? {
        virtualDevice?.let { return it }
        if (android.os.Build.VERSION.SDK_INT < 34) return null
        return runCatching {
            HiddenApiBypass.addHiddenApiExemptions("")
            val id = ensureAssocId() ?: return null
            val attr = android.content.AttributionSource.Builder(2000).setPackageName("com.android.shell").build()
            val shellCtx = object : android.content.ContextWrapper(ctx) {
                override fun getPackageName() = "com.android.shell"
                override fun getOpPackageName() = "com.android.shell"
                override fun getAttributionSource() = attr
                override fun getApplicationContext() = this
            }
            val binder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("virtualdevice"))
            val mgr = Class.forName("android.companion.virtual.IVirtualDeviceManager\$Stub")
                .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            val vdmCls = Class.forName("android.companion.virtual.VirtualDeviceManager")
            val ctor = vdmCls.getDeclaredConstructor(Class.forName("android.companion.virtual.IVirtualDeviceManager"), Context::class.java)
                .apply { isAccessible = true }
            val vdm = ctor.newInstance(mgr, shellCtx)
            val pb = Class.forName("android.companion.virtual.VirtualDeviceParams\$Builder").getConstructor().newInstance()
            pb.javaClass.getMethod("setLockState", Int::class.javaPrimitiveType).invoke(pb, 1)
            pb.javaClass.getMethod("setName", String::class.java).invoke(pb, "GlassDriveVD")
            val params = pb.javaClass.getMethod("build").invoke(pb)
            vdmCls.getMethod("createVirtualDevice", Int::class.javaPrimitiveType, Class.forName("android.companion.virtual.VirtualDeviceParams"))
                .invoke(vdm, id, params)
                ?.also { vd ->
                    if (wrapBinder) {
                        val internal = vd.javaClass.getDeclaredField("mVirtualDeviceInternal").apply { isAccessible = true }.get(vd)
                        val ivdField = internal.javaClass.getDeclaredField("mVirtualDevice").apply { isAccessible = true }
                        val rawIvd = ivdField.get(internal) as android.os.IInterface
                        runCatching {
                            val wrappedIvd = Class.forName("android.companion.virtual.IVirtualDevice\$Stub")
                                .getMethod("asInterface", IBinder::class.java)
                                .invoke(null, ShizukuBinderWrapper(rawIvd.asBinder()))
                            ivdField.set(internal, wrappedIvd)
                        }.onFailure { log("virtual device binder wrap skipped: $it") }
                    }
                    virtualDevice = vd
                    log("virtual device created (assoc=$id wrap=$wrapBinder)")
                }
        }.onFailure { log("virtual device unavailable: ${it.cause ?: it}") }.getOrNull()
    }

    private fun ensureAssocId(): Int? {
        assocId?.let { return it }
        val pat = Regex("""Association\{mId=(\d+),.*?mPackageName='com\.android\.shell'.*?COMPANION_DEVICE_APP_STREAMING""")
        pat.find(shellSync("cmd companiondevice list 0"))?.groupValues?.get(1)?.toIntOrNull()?.let { assocId = it; return it }
        val out = shellSync("cmd companiondevice associate 0 com.android.shell 02:00:00:00:00:42 android.app.role.COMPANION_DEVICE_APP_STREAMING")
        return Regex("""mId=(\d+)""").find(out)?.groupValues?.get(1)?.toIntOrNull()?.also { assocId = it }
    }

    /** The display service as seen through Shizuku (calls run as shell). */
    private fun shellDisplayService(): Any {
        HiddenApiBypass.addHiddenApiExemptions("")
        val stub = Class.forName("android.hardware.display.IDisplayManager\$Stub")
        return stub.getMethod("asInterface", IBinder::class.java).invoke(null, ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display")))!!
    }

    private val globalLock = Any()

    /**
     * Runs [block] while the process-wide DisplayManagerGlobal talks to the display service as shell,
     * then puts our own connection back. Short (one display creation); [globalLock] keeps two such
     * calls from interleaving.
     */
    private fun <T> asShellDisplayGlobal(block: () -> T): T = synchronized(globalLock) {
        val cls = Class.forName("android.hardware.display.DisplayManagerGlobal")
        val global = cls.getMethod("getInstance").invoke(null)
        val field = cls.getDeclaredField("mDm").apply { isAccessible = true }
        val own = field.get(global)
        field.set(global, shellDisplayService())
        try { block() } finally { field.set(global, own) }
    }

    /** A DisplayManager bound to the display service through Shizuku, attributing calls to shell. */
    private fun shellDisplayManager(ctx: Context): DisplayManager {
        HiddenApiBypass.addHiddenApiExemptions("")
        val stub = Class.forName("android.hardware.display.IDisplayManager\$Stub")
        val service = stub.getMethod("asInterface", IBinder::class.java).invoke(null, ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display")))
        val global = Class.forName("android.hardware.display.DisplayManagerGlobal")
            .getDeclaredConstructors().single { it.parameterTypes.size == 1 }
            .apply { isAccessible = true }.newInstance(service)
        val shell = object : android.content.ContextWrapper(ctx) {
            override fun getPackageName() = "com.android.shell"
            override fun getOpPackageName() = "com.android.shell"
        }
        val dm = DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(shell)
        DisplayManager::class.java.getDeclaredField("mGlobal").apply { isAccessible = true }.set(dm, global)
        return dm
    }

    /** A car view for [pkg] got a surface: show that app's display on it (create + launch once). */
    fun attach(ctx: Context, pkg: String, surface: Surface, w: Int, h: Int, dpi: Int, log: (String) -> Unit): Boolean {
        this.log = log
        log("Shizuku: available=$available permitted=$permitted uid=${runCatching { Shizuku.getUid() }.getOrDefault(-1)}")
        if (!permitted) return false
        val d = displays[pkg]
        if (d == null) {
            val vd = createAppDisplay(ctx, "GlassDrive $pkg", w, h, dpi, surface)
            displays[pkg] = vd
            log("app display ${vd.display.displayId} for $pkg ${w}x${h}")
            setLocalIme(vd.display.displayId)
        } else {
            d.resize(w, h, dpi); d.surface = surface
        }
        val first = started.add(pkg)
        val wasDetached = detached.remove(pkg)
        if (first) show(ctx, pkg, null) else ensureRunning(ctx, pkg)
        if (wasDetached) log("app reattached: $pkg")
        startWatchdog(ctx, pkg)
        return true
    }

    fun detach(pkg: String) { displays[pkg]?.surface = null; detached.add(pkg) }

    fun displayIdOf(pkg: String): Int? = displays[pkg]?.display?.displayId

    /** Starts [pkg] on its car display; Maps with [dest] goes straight into navigation. */
    fun launch(ctx: Context, pkg: String, dest: String?) {
        val id = displays[pkg]?.display?.displayId ?: return
        val target = targetFor(ctx, pkg, dest) ?: return
        lastLaunch[pkg] = SystemClock.elapsedRealtime()
        // CLEAR_TASK recreates stale tasks that remain paused after the phone screen/dream changes.
        shell("am force-stop $pkg; am start --display $id -f 0x10008000 $target")
    }

    /** Bring [pkg] to its car display without killing it (fast path when already running). */
    fun show(ctx: Context, pkg: String, dest: String?) {
        val id = displays[pkg]?.display?.displayId ?: return
        val target = targetFor(ctx, pkg, dest) ?: return
        lastLaunch[pkg] = SystemClock.elapsedRealtime()
        shell("am start --display $id -f 0x10008000 $target")
    }

    fun relaunch(ctx: Context, pkg: String) {
        started.add(pkg)
        show(ctx, pkg, null)
    }

    /** Every [WATCHDOG_MS] while [pkg] is projected: a stopped task means a black pane, so relaunch. */
    private fun startWatchdog(ctx: Context, pkg: String) {
        watchdogs.remove(pkg)?.let(main::removeCallbacks)
        val tick = object : Runnable {
            override fun run() {
                if (pkg !in started) return
                ensureRunning(ctx, pkg)
                main.postDelayed(this, WATCHDOG_MS)
            }
        }
        watchdogs[pkg] = tick
        main.postDelayed(tick, WATCHDOG_MS)
    }

    /**
     * Safety net for an app that ended up STOPPED on its display anyway: a black pane the driver
     * cannot fix. Relaunch it, backing off between tries and never giving up; the counter resets
     * once the app is resumed again. One `dumpsys` per tick, so the tick is slow on purpose.
     */
    fun ensureRunning(ctx: Context, pkg: String) {
        // swapped out (nav app kept for a fast swap back): no surface, STOPPED is expected
        if (pkg in detached) return
        val id = displays[pkg]?.display?.displayId ?: return
        // First `state=` line after the package's task line: RESUMED/PAUSED is fine, STOPPED or absent is black.
        shell("dumpsys activity activities | awk -v d=\"Display #$id \" 'index(\$0,d)==1{f=1;next} f&&/^Display #/{f=0} f&&/$pkg/{p=1} f&&p&&/state=/{print; exit}'") { out ->
            val state = out.trim()
            val now = SystemClock.elapsedRealtime()
            // INITIALIZING is a launch in progress; only count it as black when it no longer progresses.
            val starting = state.contains("INITIALIZING") && now - (lastLaunch[pkg] ?: 0) < 10_000
            if (starting || state.contains("RESUMED") || state.contains("PAUSED")) {
                recoveryAttempts[pkg] = 0; return@shell
            }
            if (now - (lastRecovery[pkg] ?: 0) < 8_000L * minOf(recoveryAttempts[pkg] ?: 1, 6)) return@shell
            lastRecovery[pkg] = now
            val attempt = (recoveryAttempts[pkg] ?: 0) + 1
            recoveryAttempts[pkg] = attempt
            log("app recovery: pkg=$pkg display=$id state=${state.ifBlank { "missing" }} attempt=$attempt")
            if (attempt <= 1) show(ctx, pkg, null) else launch(ctx, pkg, null)
        }
    }

    private fun targetFor(ctx: Context, pkg: String, dest: String?): String? = when {
        dest != null -> "-a android.intent.action.VIEW -d '${"google.navigation:q=" + Uri.encode(dest)}' $pkg"
        // Google Maps' driving mode ("free nav"): no Explore/You/Contribute phone UI, the closest thing
        // to the Android Auto map (Paul 17.12.: "Maps ist normal wie am Handy, nicht wie in AA")
        pkg == MAPS -> "-a android.intent.action.VIEW -d 'google.navigation:/?free=1&mode=d&entry=fnls' $MAPS"
        pkg in directActivities -> "-n ${directActivities[pkg]}"
        else -> ctx.packageManager.getLaunchIntentForPackage(pkg)?.component?.let { "-n ${it.flattenToShortString()}" }
    }

    fun navigate(ctx: Context, dest: String) = launch(ctx, MAPS, dest)

    /**
     * [pkg] leaves the car screen: its display goes away, so Android hands the app back to the phone
     * screen. Without this an app opened in the car could not be opened on the phone any more
     * (tested 17.12.: the launcher only brought it to front on the hidden car display).
     */
    fun releaseApp(pkg: String) {
        watchdogs.remove(pkg)?.let(main::removeCallbacks)
        started.remove(pkg); detached.remove(pkg); recoveryAttempts.remove(pkg)
        displays.remove(pkg)?.let { d -> log("app display released: $pkg"); runCatching { d.release() } }
    }

    fun release() {
        stopWatch()
        watchdogs.values.forEach(main::removeCallbacks); watchdogs.clear(); lastRecovery.clear(); lastLaunch.clear()
        displays.values.forEach { it.release() }; displays.clear(); started.clear(); recoveryAttempts.clear()
        runCatching { (virtualDevice as? AutoCloseable)?.close() }; virtualDevice = null
    }

    /**
     * Paul 17.12.: apps open in the car could not be used on the phone (the launcher only brought
     * them to front on their hidden car display). Watches the system's activity starts; when the
     * phone's user (phone on and unlocked) opens such an app, [onPhoneOpen] hands it back.
     * Our own starts come from shell (uid 2000), the app's own from its uid: both ignored.
     */
    var onPhoneOpen: ((String) -> Unit)? = null
    @Volatile private var startWatch: Process? = null
    private val startPkg = Regex("cmp=([^/ }]+)/")
    private val startUid = Regex("from uid (\\d+)")

    fun watchPhoneStarts(ctx: Context) {
        if (startWatch != null) return
        val app = ctx.applicationContext
        thread(name = "start-watch", isDaemon = true) {
            runCatching {
                val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
                m.isAccessible = true
                val p = m.invoke(null, arrayOf("logcat", "-b", "system", "-T", "1", "-v", "brief", "ActivityTaskManager:I", "*:S"), null, null) as Process
                startWatch = p
                val pm = app.packageManager
                val power = app.getSystemService(android.os.PowerManager::class.java)
                val keyguard = app.getSystemService(android.app.KeyguardManager::class.java)
                p.inputStream.bufferedReader().forEachLine { line ->
                    if (!line.contains("START u0")) return@forEachLine
                    val pkg = startPkg.find(line)?.groupValues?.get(1) ?: return@forEachLine
                    if (pkg !in displays || pkg in detached) return@forEachLine
                    val uid = startUid.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEachLine
                    val own = runCatching { pm.getPackageUid(pkg, 0) }.getOrDefault(-1)
                    if (uid == 2000 || uid == own || uid == android.os.Process.myUid()) return@forEachLine
                    if (!power.isInteractive || keyguard.isKeyguardLocked) return@forEachLine
                    log("phone opened $pkg: back to the phone")
                    main.post { onPhoneOpen?.invoke(pkg) }
                }
            }.onFailure { log("start watch: $it") }
            startWatch = null
        }
    }

    fun stopWatch() { startWatch?.destroy(); startWatch = null }

    /** [pkg] now runs on the phone screen (after [releaseApp]). */
    fun showOnPhone(ctx: Context, pkg: String) {
        val c = ctx.packageManager.getLaunchIntentForPackage(pkg)?.component ?: return
        shell("sleep 0.4; am start --display 0 -f 0x10000000 -n ${c.flattenToShortString()}")
    }

    /** Runs a shell command synchronously with Shizuku's shell rights. */
    fun shellSync(cmd: String): String = runCatching {
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        p.waitFor()
        out
    }.onFailure { log("shellSync failed: $it") }.getOrDefault("")

    /** Runs a shell command with Shizuku's shell rights (newProcess is hidden in API 13, still there). */
    fun shell(cmd: String, onDone: (String) -> Unit = {}) = thread(name = "app-shell") {
        val out = shellSync(cmd)
        log("shell: $cmd -> ${out.trim().lines().lastOrNull() ?: ""}")
        onDone(out)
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
    /** [text] into the focused field of [pkg]'s car display: clipboard, paste, enter. */
    fun typeText(ctx: Context, pkg: String, text: String) {
        val id = displays[pkg]?.display?.displayId ?: return
        if (TypeService.type(id, text)) return
        log("type: no text field or keyboard service off (display $id)")
    }

    private fun setLocalIme(displayId: Int) = runCatching {
        HiddenApiBypass.addHiddenApiExemptions("")
        val wb = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("window"))
        val wm = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, wb)
        wm.javaClass.getMethod("setDisplayImePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).invoke(wm, displayId, 0)
    }.onFailure { log("ime policy: $it") }
}