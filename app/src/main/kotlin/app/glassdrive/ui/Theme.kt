package app.glassdrive.ui

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.PowerManager
import android.view.animation.PathInterpolator
import app.glassdrive.GdApp
import app.glassdrive.car.CarState
import app.glassdrive.core.design.Tokens
import java.util.Calendar

/**
 * The resolved look: light or dark palette and the effect level, from settings, the car (night
 * from the radio) and the phone (memory, battery saver, heat). Listeners rebuild the car UI.
 */
object Theme {
    var palette: Tokens.Palette = Tokens.DARK; private set
    var glass: Tokens.Glass = Tokens.GLASS_FULL; private set
    private val listeners = mutableListOf<() -> Unit>()
    private var fonts: Map<Int, Typeface> = emptyMap()
    private var displayFont: Typeface? = null

    val dark get() = palette.name == Tokens.DARK.name

    // ---- phone look: the GlassDrive app on the phone itself follows the phone's light/dark mode
    // and draws reduced glass. Kept apart from the car look, so opening the app on the phone never
    // changes the picture in the car.
    var phonePalette: Tokens.Palette = Tokens.DARK; private set
    val phoneGlass: Tokens.Glass get() = Tokens.GLASS_REDUCED

    fun refreshPhone(ctx: Context) {
        val ui = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        phonePalette = if (ui == Configuration.UI_MODE_NIGHT_NO) Tokens.LIGHT else Tokens.DARK
    }

    /** True for views on the car display (virtual display), false on the phone's own screen. */
    fun isCar(ctx: Context): Boolean = runCatching { ctx.display.displayId != android.view.Display.DEFAULT_DISPLAY }.getOrDefault(false)

    fun palette(car: Boolean) = if (car) palette else phonePalette
    fun glass(car: Boolean) = if (car) glass else phoneGlass
    fun palette(ctx: Context) = palette(isCar(ctx))
    fun glass(ctx: Context) = glass(isCar(ctx))
    fun dark(ctx: Context) = palette(ctx).name == Tokens.DARK.name

    fun observe(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    /** Recomputes palette and glass; notifies listeners if anything changed. */
    fun refresh(ctx: Context) {
        if (forced) return
        val s = GdApp.of(ctx).settings
        val night = when (s.theme) {
            "light" -> false
            "dark" -> true
            else -> CarState.night ?: systemOrClockNight(ctx)
        }
        val p = withAccent(if (night) Tokens.DARK else Tokens.LIGHT, s.accent, night)
        val g = if (s.effects == "auto") autoGlass(ctx) else Tokens.glass(s.effects)
        if (p != palette || g != glass) {
            palette = p; glass = g
            listeners.toList().forEach { it() }
        }
    }

    /** Accent colours (dark-mode tone, light-mode tone). */
    val ACCENTS = linkedMapOf(
        "blue" to (0xFF8AB4F8.toInt() to 0xFF2F63E6.toInt()),
        "teal" to (0xFF6FD6D0.toInt() to 0xFF00897B.toInt()),
        "green" to (0xFF81C995.toInt() to 0xFF1E8E4E.toInt()),
        "purple" to (0xFFC58AF9.toInt() to 0xFF7B3FD1.toInt()),
        "orange" to (0xFFFCAD70.toInt() to 0xFFD2600A.toInt()),
        "pink" to (0xFFF48FB1.toInt() to 0xFFC2185B.toInt()),
    )

    private fun withAccent(p: Tokens.Palette, accent: String, night: Boolean): Tokens.Palette {
        if (accent == "blue") return p
        val (d, l) = ACCENTS[accent] ?: return p
        val a = if (night) d else l
        return p.copy(accent = a, accentSoft = (a and 0xFFFFFF) or (if (night) 0x40000000 else 0x33000000))
    }

    /** For previews and screenshots: force a combination. */
    @Volatile private var forced = false

    /** Back to automatic after [force]. */
    fun unforce(ctx: Context) { forced = false; refresh(ctx) }

    fun force(p: Tokens.Palette, g: Tokens.Glass) {
        forced = true
        if (p === palette && g == glass) return
        palette = p; glass = g
        listeners.toList().forEach { it() }
    }

    private fun systemOrClockNight(ctx: Context): Boolean {
        val ui = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (ui == Configuration.UI_MODE_NIGHT_YES) return true
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h < 7 || h >= 19
    }

    private fun autoGlass(ctx: Context): Tokens.Glass {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val pm = ctx.getSystemService(PowerManager::class.java)
        val hot = pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        return Tokens.autoGlass(mi.totalMem / (1024 * 1024), pm.isPowerSaveMode, hot)
    }

    /** Inter in the weights of the token styles (400/500/600). */
    fun font(ctx: Context, weight: Int, display: Boolean = false): Typeface {
        if (fonts.isEmpty()) {
            fonts = listOf(400, 500, 600).associateWith { w ->
                runCatching {
                    Typeface.Builder(ctx.assets, "fonts/Inter-GlassDrive.ttf").setFontVariationSettings("'wght' $w, 'opsz' 18").build()
                }.getOrDefault(Typeface.create(Typeface.DEFAULT, w, false))
            }
            displayFont = runCatching {
                Typeface.Builder(ctx.assets, "fonts/Inter-GlassDrive.ttf").setFontVariationSettings("'wght' 600, 'opsz' 32").build()
            }.getOrNull()
        }
        if (display) return displayFont ?: fonts.getValue(600)
        return fonts[weight] ?: fonts.getValue(500)
    }

    fun interpolator(c: Tokens.Curve) = PathInterpolator(c.x1, c.y1, c.x2, c.y2)
}

/** dp/sp helpers for the context of the car display (its own density). */
fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Number): Float = v.toFloat() * resources.displayMetrics.density
