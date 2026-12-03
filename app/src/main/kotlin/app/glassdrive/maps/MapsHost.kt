package app.glassdrive.maps

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.net.Uri
import android.os.IBinder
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
 * Google Maps on a GlassDrive-owned virtual display (see docs/maps-feasibility.md).
 * Shizuku (shell rights) starts Maps on that display and injects the car's touches into it.
 */
object MapsHost {
    const val MAPS = "com.google.android.apps.maps"
    private const val REQUEST = 4711

    private var display: VirtualDisplay? = null
    private var started = false
    private var inputManager: Any? = null
    private var inject: java.lang.reflect.Method? = null
    private var log: (String) -> Unit = {}

    val available get() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    val permitted get() = available && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun mapsInstalled(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(MAPS, 0) }.isSuccess

    fun requestPermission() { if (available && !permitted) runCatching { Shizuku.requestPermission(REQUEST) } }

    /** The car view got a surface: show the Maps display on it (creating it and starting Maps once). */
    fun attach(ctx: Context, surface: Surface, w: Int, h: Int, dpi: Int, log: (String) -> Unit): Boolean {
        this.log = log
        if (!permitted) return false
        val d = display
        if (d == null) {
            display = ctx.getSystemService(DisplayManager::class.java).createVirtualDisplay("GlassDrive Maps", w, h, dpi, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            log("maps display ${display!!.display.displayId} ${w}x$h")
        } else {
            d.resize(w, h, dpi); d.surface = surface
        }
        if (!started) { started = true; launch(null) }
        return true
    }

    fun detach() { display?.surface = null }

    /** Starts Maps on the car display; with [dest] straight into navigation. */
    fun launch(dest: String?) {
        val id = display?.display?.displayId ?: return
        val target = if (dest == null) "-n $MAPS/com.google.android.maps.MapsActivity"
        else "-a android.intent.action.VIEW -d '${"google.navigation:q=" + Uri.encode(dest)}' $MAPS"
        shell("am start --display $id $target")
    }

    fun release() { display?.release(); display = null; started = false }

    /** Runs a shell command with Shizuku's shell rights (newProcess is hidden in API 13, still there). */
    fun shell(cmd: String) = thread(name = "maps-shell") {
        runCatching {
            val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
            p.waitFor()
            log("shell: $cmd -> ${out.trim().lines().lastOrNull() ?: ""}")
        }.onFailure { log("shell failed: $it") }
    }

    /** Re-targets a touch from the car view to the Maps display and injects it with shell rights. */
    fun touch(e: MotionEvent) {
        val id = display?.display?.displayId ?: return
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
        }.onFailure { log("maps touch: $it") }
    }

    @Suppress("unused") private fun now() = SystemClock.uptimeMillis()
}
