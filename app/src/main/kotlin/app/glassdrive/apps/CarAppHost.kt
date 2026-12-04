package app.glassdrive.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Rect
import android.location.Location
import android.os.Handler
import android.os.IBinder
import android.os.IInterface
import android.os.Looper
import android.view.Surface
import androidx.car.app.AppInfo
import androidx.car.app.CarContext
import androidx.car.app.HandshakeInfo
import androidx.car.app.IAppHost
import androidx.car.app.IAppManager
import androidx.car.app.ICarApp
import androidx.car.app.ICarHost
import androidx.car.app.IOnDoneCallback
import androidx.car.app.ISurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.serialization.Bundleable
import androidx.car.app.versioning.CarAppApiLevels

/**
 * Minimal Car App Library host: binds a CarAppService (Melo), does the handshake and lifecycle,
 * gives it a Surface to draw on and forwards gestures. Templates are fetched and logged only;
 * surface apps (navigation/weather category with their own rendering) show everything themselves.
 */
class CarAppHost(private val ctx: Context, val component: ComponentName, private val log: (String) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private var app: ICarApp? = null
    private var appManager: IAppManager? = null
    private var surfaceCallback: ISurfaceCallback? = null
    private var surface: SurfaceContainer? = null
    private var bound = false
    var connected = false
        private set
    /** Called on the main thread when the app could not be hosted (e.g. GlassDrive not allowed). */
    var onFailed: ((String) -> Unit)? = null
    /** Called once the app has a template and a surface, i.e. it really renders. */
    var onReady: (() -> Unit)? = null
    private var hasTemplate = false
    private var hasSurfaceCallback = false
    private fun ready() { if (hasTemplate && hasSurfaceCallback) main.post { onReady?.invoke() } }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            app = ICarApp.Stub.asInterface(binder)
            log("car app bound: ${component.flattenToShortString()}")
            start()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            connected = false; app = null; log("car app disconnected")
            main.post { onFailed?.invoke("disconnected") }
        }
    }

    fun connect(): Boolean {
        if (bound) return true
        bound = runCatching { ctx.bindService(Intent("androidx.car.app.CarAppService").setComponent(component), conn, Context.BIND_AUTO_CREATE) }
            .onFailure { log("car app bind failed: $it") }.getOrDefault(false)
        return bound
    }

    fun disconnect() {
        surfaceDestroyed()
        val a = app
        if (a != null) runCatching { a.onAppPause(done("pause")); a.onAppStop(done("stop")) }
        if (bound) runCatching { ctx.unbindService(conn) }
        bound = false; connected = false; app = null; appManager = null; surfaceCallback = null
        hasTemplate = false; hasSurfaceCallback = false
    }

    private fun start() {
        val a = app ?: return
        a.getAppInfo(done("appInfo") { info ->
            val ai = info as? AppInfo
            val level = minOf(ai?.latestCarAppApiLevel ?: CarAppApiLevels.getLatest(), CarAppApiLevels.getLatest())
            log("car app info: api ${ai?.minCarAppApiLevel}..${ai?.latestCarAppApiLevel}, using $level")
            a.onHandshakeCompleted(Bundleable.create(HandshakeInfo(ctx.packageName, level)), done("handshake") {
                a.onAppCreate(carHost, Intent().setComponent(component), ctx.resources.configuration, done("create") {
                    a.onAppStart(done("start") { a.onAppResume(done("resume") { connected = true }) })
                    a.getManager(CarContext.APP_SERVICE, done("manager") { m ->
                        appManager = when (m) {
                            is IAppManager -> m
                            is IInterface -> IAppManager.Stub.asInterface(m.asBinder())
                            is IBinder -> IAppManager.Stub.asInterface(m)
                            else -> null
                        }
                        fetchTemplate()
                    })
                })
            })
        })
    }

    private fun fetchTemplate() {
        appManager?.getTemplate(done("template") { t ->
            log("car app template: ${t?.javaClass?.simpleName} ${(t as? androidx.car.app.model.TemplateWrapper)?.template?.javaClass?.simpleName}")
            hasTemplate = true; ready()
        })
    }

    /** The car UI's view for the app got a surface (or a new size). */
    fun surfaceAvailable(s: Surface, width: Int, height: Int, dpi: Int) {
        surface = SurfaceContainer(s, width, height, dpi)
        pushSurface()
    }

    fun surfaceDestroyed() {
        val c = surface ?: return
        surface = null
        runCatching { surfaceCallback?.onSurfaceDestroyed(Bundleable.create(c), done("surfaceDestroyed")) }
    }

    private fun pushSurface() {
        val cb = surfaceCallback ?: return
        val c = surface ?: return
        runCatching {
            cb.onSurfaceAvailable(Bundleable.create(c), done("surfaceAvailable"))
            val r = Rect(0, 0, c.width, c.height)
            cb.onVisibleAreaChanged(r, done("visibleArea"))
            cb.onStableAreaChanged(r, done("stableArea"))
        }.onFailure { log("car app surface: $it") }
    }

    fun click(x: Float, y: Float) = runCatching { surfaceCallback?.onClick(x, y) }
    fun scroll(dx: Float, dy: Float) = runCatching { surfaceCallback?.onScroll(dx, dy) }
    fun fling(vx: Float, vy: Float) = runCatching { surfaceCallback?.onFling(vx, vy) }
    fun back() = runCatching { appManager?.onBackPressed(done("back")) }

    private val appHost = object : IAppHost.Stub() {
        override fun invalidate() { main.post { fetchTemplate() } }
        override fun showToast(text: CharSequence?, duration: Int) { log("car app toast: $text") }
        override fun setSurfaceCallback(callback: ISurfaceCallback?) {
            log("car app surface callback ${if (callback != null) "set" else "cleared"}")
            surfaceCallback = callback
            if (callback != null) { hasSurfaceCallback = true; ready() }
            main.post { pushSurface() }
        }
        override fun sendLocation(location: Location?) {}
        override fun showAlert(alert: Bundleable?) { log("car app alert") }
        override fun dismissAlert(alertId: Int) {}
        override fun openMicrophone(request: Bundleable?): Bundleable? = null
    }

    private val carHost = object : ICarHost.Stub() {
        override fun startCarApp(intent: Intent?) { log("car app wants to start: $intent") }
        override fun getHost(type: String?): IBinder? = when (type) {
            CarContext.APP_SERVICE -> appHost.asBinder()
            else -> { log("car app asked for host '$type' (not provided)"); null }
        }
        override fun finish() { log("car app finished"); main.post { disconnect(); onFailed?.invoke("finished") } }
    }

    /** IOnDoneCallback that unwraps the Bundleable and continues on the main thread. */
    private fun done(what: String, next: (Any?) -> Unit = {}) = object : IOnDoneCallback.Stub() {
        override fun onSuccess(response: Bundleable?) {
            val v = runCatching { response?.get() }.getOrNull()
            main.post { runCatching { next(v) }.onFailure { log("car app $what: $it") } }
        }
        override fun onFailure(failure: Bundleable?) {
            val msg = runCatching { failure?.get()?.toString() }.getOrNull()
            log("car app $what failed: $msg")
            main.post { onFailed?.invoke("$what: $msg") }
        }
    }
}
