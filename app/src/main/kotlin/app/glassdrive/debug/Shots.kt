package app.glassdrive.debug

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import app.glassdrive.car.CarUi
import app.glassdrive.core.design.Tokens
import app.glassdrive.screen.DisplayHost
import app.glassdrive.ui.Theme
import app.glassdrive.util.L
import java.io.File

/**
 * Renders a car screen offscreen at any radio size and density (virtual display into an
 * ImageReader) and saves a PNG. Stands in for an emulator with many display profiles.
 */
object Shots {
    private val main = Handler(Looper.getMainLooper())

    fun render(ctx: Context, screen: String, w: Int, h: Int, dpi: Int, theme: String, fx: String, out: File, settleMs: Long = 1_200, done: (Boolean) -> Unit) {
        Theme.force(if (theme == "light") Tokens.LIGHT else Tokens.DARK, Tokens.glass(fx))
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        val host = DisplayHost(ctx, w, h, dpi, 30, reader.surface, { CarUi.screen(it, screen) })
        var frames = 0
        var latest: android.media.Image? = null
        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.let { latest?.close(); latest = it; frames++ } }, main)
        main.postDelayed({ host.redraw() }, settleMs)
        fun grab(triesLeft: Int) {
            var ok = false
            if (frames == 0 && triesLeft > 0) { host.redraw(); main.postDelayed({ grab(triesLeft - 1) }, 250); return }
            try {
                val img = latest.also { latest = null }
                if (img != null) {
                    val plane = img.planes[0]
                    val rowPx = plane.rowStride / plane.pixelStride
                    val bmp = Bitmap.createBitmap(rowPx, h, Bitmap.Config.ARGB_8888)
                    bmp.copyPixelsFromBuffer(plane.buffer)
                    img.close()
                    val crop = Bitmap.createBitmap(bmp, 0, 0, w, h)
                    out.parentFile?.mkdirs()
                    out.outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    ok = true
                    L.i("shot", "saved ${out.name} ${w}x$h@$dpi $theme $fx ($frames frames)")
                } else L.w("shot", "no picture after ${settleMs} ms")
            } catch (e: Exception) {
                L.e("shot", "failed", e)
            } finally {
                host.release()
                main.postDelayed({ reader.close() }, 300)
                Theme.unforce(ctx)
                done(ok)
            }
        }
        main.postDelayed({ grab(8) }, settleMs + 300)
    }
}
