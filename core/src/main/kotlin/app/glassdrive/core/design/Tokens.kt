package app.glassdrive.core.design

/**
 * GlassDrive design tokens: the only place where colours, sizes, radii, glass, type and motion
 * are defined. Layout code reads these, never literal numbers. [toJson] exports them as
 * design/tokens.json so NeoKit (launcher, speedometer) can share the look later.
 *
 * Units: dp for sizes, sp for type, ms for time, colours as 0xAARRGGBB.
 */
object Tokens {
    const val VERSION = 1

    object Space {
        const val XXS = 4; const val XS = 6; const val S = 10; const val M = 12
        const val L = 18; const val XL = 24; const val XXL = 36
        /** Outer margin of a car screen. */
        const val SCREEN = 16
        /** Gap between grid tiles. */
        const val GRID = 12
    }

    object Radius {
        const val XS = 8; const val S = 12; const val M = 16; const val L = 20; const val XL = 24
        const val PILL = 999
    }

    /** Minimum touch targets (car use). */
    object Touch {
        const val MIN = 56
        const val MAIN = 64
        const val HERO = 80
    }

    object IconSize {
        const val S = 20; const val M = 24; const val L = 32; const val XL = 40
        /** App tiles in the grid. */
        const val TILE = 52
        /** Line width of the own icon set, in 24-unit icon space. */
        const val STROKE = 1.9f
    }

    data class TextStyle(val sizeSp: Float, val weight: Int, val lineHeight: Float, val trackingEm: Float = 0f, val tabular: Boolean = false)

    object Type {
        /** Inter (OFL), variable: weights 400..600, optical size 14..32. */
        const val FAMILY = "Inter"
        val DISPLAY = TextStyle(44f, 600, 1.05f, -0.02f, tabular = true)   // clock, big numbers
        val TITLE = TextStyle(24f, 600, 1.15f, -0.01f)
        val HEADLINE = TextStyle(20f, 600, 1.2f)
        val BODY = TextStyle(16f, 500, 1.3f)
        val LABEL = TextStyle(15f, 500, 1.25f)
        val CAPTION = TextStyle(13f, 500, 1.3f, 0.005f)
        val MICRO = TextStyle(11f, 600, 1.2f, 0.02f)
        val NUMERIC = TextStyle(15f, 500, 1.2f, tabular = true)          // times, progress
    }

    data class Curve(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    object Motion {
        const val FAST = 120L
        const val NORMAL = 220L
        const val SLOW = 360L
        const val BANNER_IN = 320L
        const val BANNER_OUT = 240L
        /** Notification banner stays this long. */
        const val BANNER_VISIBLE = 8_000L
        const val PRESS_SCALE = 0.96f
        val STANDARD = Curve(0.2f, 0f, 0f, 1f)
        val DECELERATE = Curve(0.05f, 0.7f, 0.1f, 1f)
        val ACCELERATE = Curve(0.3f, 0f, 0.8f, 0.15f)
    }

    data class Palette(
        val name: String,
        val bgTop: Int, val bgBottom: Int,
        /** Soft colour fields of the wallpaper (blurred, static). */
        val blobs: List<Int>,
        val surfaceSolid: Int,
        val glassFill: Int, val glassFillStrong: Int, val glassPressed: Int,
        val rimTop: Int, val rimBottom: Int, val sheen: Int,
        val textPrimary: Int, val textSecondary: Int, val textTertiary: Int, val textOnAccent: Int,
        val accent: Int, val accentSoft: Int, val positive: Int, val warning: Int, val danger: Int,
        val shadow: Int, val scrim: Int, val divider: Int,
    )

    /**
     * Dark = the car look, close to Android Auto (Paul 17.12.: "fast gleich, nur schöner"): an almost
     * black calm background, dark grey cards with a faint glass rim, Google-blue accent.
     */
    val DARK = Palette(
        name = "dark",
        bgTop = 0xFF111215.toInt(), bgBottom = 0xFF0B0C0E.toInt(),
        blobs = listOf(0xFF1B2333.toInt(), 0xFF1C1A26.toInt(), 0xFF14201F.toInt()),
        surfaceSolid = 0xFF202125.toInt(),
        glassFill = 0x1CFFFFFF, glassFillStrong = 0x29FFFFFF, glassPressed = 0x3DFFFFFF,
        rimTop = 0x2EFFFFFF, rimBottom = 0x0AFFFFFF, sheen = 0x12FFFFFF,
        textPrimary = 0xFFE8EAED.toInt(), textSecondary = 0xB3E8EAED.toInt(), textTertiary = 0x80E8EAED.toInt(), textOnAccent = 0xFF0B1A33.toInt(),
        accent = 0xFF8AB4F8.toInt(), accentSoft = 0x408AB4F8, positive = 0xFF81C995.toInt(), warning = 0xFFFDD663.toInt(), danger = 0xFFF28B82.toInt(),
        shadow = 0x66000000, scrim = 0xB3000000.toInt(), divider = 0x1AFFFFFF,
    )

    val LIGHT = Palette(
        name = "light",
        bgTop = 0xFFEAEFF8.toInt(), bgBottom = 0xFFD6DFEE.toInt(),
        blobs = listOf(0xFF8DAEFF.toInt(), 0xFFC4A9FF.toInt(), 0xFF86DCD1.toInt()),
        surfaceSolid = 0xFFF6F8FC.toInt(),
        glassFill = 0x8FFFFFFF.toInt(), glassFillStrong = 0xB8FFFFFF.toInt(), glassPressed = 0xE0FFFFFF.toInt(),
        rimTop = 0xEBFFFFFF.toInt(), rimBottom = 0x5CFFFFFF, sheen = 0x8CFFFFFF.toInt(),
        textPrimary = 0xFF0D1424.toInt(), textSecondary = 0xA80D1424.toInt(), textTertiary = 0x750D1424, textOnAccent = 0xFFFFFFFF.toInt(),
        accent = 0xFF2F63E6.toInt(), accentSoft = 0x332F63E6, positive = 0xFF1E9E63.toInt(), warning = 0xFFB87400.toInt(), danger = 0xFFD93B3B.toInt(),
        shadow = 0x3D1B2A4A, scrim = 0x66101828, divider = 0x1F0D1424,
    )

    /** Effect levels: what the glass draws. Chosen in settings or automatically per device. */
    data class Glass(
        val name: String,
        /** Panels show a blurred copy of the wallpaper behind them. */
        val backdrop: Boolean,
        /** Blur radius of that copy, dp. */
        val blurDp: Int,
        val rim: Boolean,
        val sheen: Boolean,
        val shadow: Boolean,
        /** Wallpaper with colour fields (else a plain gradient). */
        val blobs: Boolean,
        /** Shadow elevation, dp. */
        val elevationDp: Int,
    )

    val GLASS_OFF = Glass("off", backdrop = false, blurDp = 0, rim = true, sheen = false, shadow = false, blobs = false, elevationDp = 0)
    val GLASS_REDUCED = Glass("reduced", backdrop = true, blurDp = 28, rim = true, sheen = false, shadow = false, blobs = true, elevationDp = 0)
    val GLASS_FULL = Glass("full", backdrop = true, blurDp = 40, rim = true, sheen = true, shadow = true, blobs = true, elevationDp = 10)

    fun glass(name: String) = when (name) { "off" -> GLASS_OFF; "reduced" -> GLASS_REDUCED; else -> GLASS_FULL }

    /**
     * Automatic effect level: full on a phone with enough memory, reduced in battery saver or with
     * little RAM, off when the phone is hot (thermal throttling) or very small.
     */
    fun autoGlass(ramMb: Long, powerSave: Boolean, thermalSevere: Boolean): Glass = when {
        thermalSevere || ramMb in 1..2_048 -> GLASS_OFF
        powerSave || ramMb in 2_049..4_096 -> GLASS_REDUCED
        else -> GLASS_FULL
    }

    // ------------------------------------------------------------------ export

    fun toJson(): String {
        val j = Json()
        j.obj {
            num("version", VERSION)
            obj("space") { num("xxs", Space.XXS); num("xs", Space.XS); num("s", Space.S); num("m", Space.M); num("l", Space.L); num("xl", Space.XL); num("xxl", Space.XXL); num("screen", Space.SCREEN); num("grid", Space.GRID) }
            obj("radius") { num("xs", Radius.XS); num("s", Radius.S); num("m", Radius.M); num("l", Radius.L); num("xl", Radius.XL); num("pill", Radius.PILL) }
            obj("touch") { num("min", Touch.MIN); num("main", Touch.MAIN); num("hero", Touch.HERO) }
            obj("icon") { num("s", IconSize.S); num("m", IconSize.M); num("l", IconSize.L); num("xl", IconSize.XL); num("tile", IconSize.TILE); num("stroke", IconSize.STROKE) }
            obj("type") {
                str("family", Type.FAMILY)
                for ((n, s) in listOf("display" to Type.DISPLAY, "title" to Type.TITLE, "headline" to Type.HEADLINE, "body" to Type.BODY,
                    "label" to Type.LABEL, "caption" to Type.CAPTION, "micro" to Type.MICRO, "numeric" to Type.NUMERIC)) obj(n) {
                    num("sizeSp", s.sizeSp); num("weight", s.weight); num("lineHeight", s.lineHeight); num("trackingEm", s.trackingEm); bool("tabular", s.tabular)
                }
            }
            obj("motion") {
                num("fastMs", Motion.FAST); num("normalMs", Motion.NORMAL); num("slowMs", Motion.SLOW)
                num("bannerInMs", Motion.BANNER_IN); num("bannerOutMs", Motion.BANNER_OUT); num("bannerVisibleMs", Motion.BANNER_VISIBLE); num("pressScale", Motion.PRESS_SCALE)
                for ((n, c) in listOf("standard" to Motion.STANDARD, "decelerate" to Motion.DECELERATE, "accelerate" to Motion.ACCELERATE)) arr(n, listOf(c.x1, c.y1, c.x2, c.y2))
            }
            for (p in listOf(DARK, LIGHT)) obj("palette." + p.name) {
                col("bgTop", p.bgTop); col("bgBottom", p.bgBottom); arrCol("blobs", p.blobs); col("surfaceSolid", p.surfaceSolid)
                col("glassFill", p.glassFill); col("glassFillStrong", p.glassFillStrong); col("glassPressed", p.glassPressed)
                col("rimTop", p.rimTop); col("rimBottom", p.rimBottom); col("sheen", p.sheen)
                col("textPrimary", p.textPrimary); col("textSecondary", p.textSecondary); col("textTertiary", p.textTertiary); col("textOnAccent", p.textOnAccent)
                col("accent", p.accent); col("accentSoft", p.accentSoft); col("positive", p.positive); col("warning", p.warning); col("danger", p.danger)
                col("shadow", p.shadow); col("scrim", p.scrim); col("divider", p.divider)
            }
            for (g in listOf(GLASS_OFF, GLASS_REDUCED, GLASS_FULL)) obj("glass." + g.name) {
                bool("backdrop", g.backdrop); num("blurDp", g.blurDp); bool("rim", g.rim); bool("sheen", g.sheen); bool("shadow", g.shadow); bool("blobs", g.blobs); num("elevationDp", g.elevationDp)
            }
        }
        return j.toString()
    }

    /** Minimal pretty JSON writer (keys in insertion order). */
    private class Json {
        private val b = StringBuilder()
        private var indent = 0
        private val first = ArrayDeque<Boolean>()

        private fun key(k: String?) {
            if (first.isNotEmpty()) { if (!first.last()) b.append(','); first[first.size - 1] = false }
            if (k != null) { b.append('\n').append("  ".repeat(indent)).append('"').append(k).append("\": ") }
        }
        fun obj(block: Json.() -> Unit) { b.append('{'); open(); block(); close('}') }
        fun obj(k: String, block: Json.() -> Unit) { key(k); obj(block) }
        private fun open() { indent++; first.addLast(true) }
        private fun close(c: Char) { indent--; first.removeLast(); b.append('\n').append("  ".repeat(indent)).append(c) }
        fun num(k: String, v: Number) { key(k); b.append(if (v is Float) fmt(v) else v.toString()) }
        fun str(k: String, v: String) { key(k); b.append('"').append(v).append('"') }
        fun bool(k: String, v: Boolean) { key(k); b.append(v) }
        fun col(k: String, v: Int) { key(k); b.append('"').append("#%08X".format(v)).append('"') }
        fun arr(k: String, v: List<Float>) { key(k); b.append(v.joinToString(", ", "[", "]") { fmt(it) }) }
        fun arrCol(k: String, v: List<Int>) { key(k); b.append(v.joinToString(", ", "[", "]") { "\"#%08X\"".format(it) }) }
        private fun fmt(f: Float) = if (f == f.toLong().toFloat()) f.toLong().toString() else f.toString()
        override fun toString() = b.toString() + "\n"
    }
}
