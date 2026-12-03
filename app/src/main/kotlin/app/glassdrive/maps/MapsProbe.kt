package app.glassdrive.maps

import android.app.ActivityOptions
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import app.glassdrive.car.Voice
import java.io.File

/**
 * Feasibility probe (M6): can Google Maps run on a virtual display that GlassDrive owns?
 * Creates displays with different flags, tries to launch Maps there as this app, and saves what
 * the display shows to files/maps_probe_<flags>.png. Shell launches are tried from adb.
 */
object MapsProbe {
    private val keep = ArrayList<Pair<VirtualDisplay, ImageReader>>()

    fun run(ctx: Context, log: (String) -> Unit) {
        val dm = ctx.getSystemService(DisplayManager::class.java)
        val variants = mapOf(
            "private" to 0,
            "public_own" to (DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY),
            "public_own_presentation" to (DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION),
        )
        for ((name, flags) in variants) {
            val reader = ImageReader.newInstance(1280, 720, PixelFormat.RGBA_8888, 2)
            val vd = runCatching { dm.createVirtualDisplay("GlassDrive maps $name", 1280, 720, 160, reader.surface, flags) }
                .onFailure { log("maps probe $name: create failed: $it") }.getOrNull() ?: continue
            keep += vd to reader
            val id = vd.display.displayId
            log("maps probe $name: display $id created")
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle()
            runCatching { ctx.startActivity(Voice.mapsIntent("Brandenburger Tor, Berlin"), opts) }
                .onSuccess { log("maps probe $name: startActivity ok") }
                .onFailure { log("maps probe $name: startActivity failed: $it") }
            Handler(Looper.getMainLooper()).postDelayed({ snapshot(ctx, name, reader, log) }, 8000)
        }
    }

    private fun snapshot(ctx: Context, name: String, reader: ImageReader, log: (String) -> Unit) {
        val img = reader.acquireLatestImage() ?: run { log("maps probe $name: no frame"); return }
        val p = img.planes[0]
        val bmp = Bitmap.createBitmap(p.rowStride / p.pixelStride, img.height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(p.buffer)
        img.close()
        File(ctx.filesDir, "maps_probe_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        log("maps probe $name: frame saved")
    }

    fun snapshotAll(ctx: Context, log: (String) -> Unit) =
        keep.forEach { (vd, r) -> snapshot(ctx, vd.display.name.substringAfterLast(' ') + "_again", r, log) }

    /** Display ids of the probe displays, for `adb shell am start --display`. */
    fun ids() = keep.map { it.first.display.displayId }

    fun release() { keep.forEach { it.first.release(); it.second.close() }; keep.clear() }
}
