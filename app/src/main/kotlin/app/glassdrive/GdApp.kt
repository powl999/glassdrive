package app.glassdrive

import android.app.Application
import android.content.Context
import app.glassdrive.util.L

class GdApp : Application() {
    lateinit var settings: Settings
        private set

    override fun onCreate() {
        super.onCreate()
        L.init(this)
        settings = Settings(this)
        L.i("app", "start ${BuildConfig.VERSION_NAME} sdk ${android.os.Build.VERSION.SDK_INT} ${android.os.Build.MODEL}")
    }

    companion object {
        fun of(ctx: Context) = ctx.applicationContext as GdApp
    }
}
