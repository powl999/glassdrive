package app.glassdrive.core.design

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TokensTest {
    /** design/assets/tokens.json is generated from the code; UPDATE_TOKENS=1 rewrites it. */
    @Test fun exportIsInSync() {
        val f = File("../design/assets/tokens.json")
        val json = Tokens.toJson()
        if (System.getenv("UPDATE_TOKENS") == "1" || !f.exists()) f.writeText(json)
        assertEquals(f.readText(), json, "design/assets/tokens.json is stale: run UPDATE_TOKENS=1 ./gradlew :core:test")
    }

    @Test fun touchTargetsAreCarSized() {
        assertTrue(Tokens.Touch.MIN >= 56)
        assertTrue(Tokens.Touch.MAIN > Tokens.Touch.MIN && Tokens.Touch.HERO > Tokens.Touch.MAIN)
    }

    /** WCAG contrast of primary/secondary text on the solid surface and on the gradient. */
    @Test fun textContrast() {
        for (p in listOf(Tokens.DARK, Tokens.LIGHT)) {
            for (bg in listOf(p.surfaceSolid, p.bgTop, p.bgBottom)) {
                assertTrue(contrast(p.textPrimary, bg) >= 7.0, "${p.name} primary on ${"%08X".format(bg)}: ${contrast(p.textPrimary, bg)}")
                assertTrue(contrast(p.textSecondary, bg) >= 4.5, "${p.name} secondary on ${"%08X".format(bg)}: ${contrast(p.textSecondary, bg)}")
            }
            assertTrue(contrast(p.textOnAccent, p.accent) >= 3.0, "${p.name} on accent")
        }
    }

    @Test fun autoGlass() {
        assertEquals("full", Tokens.autoGlass(8_000, false, false).name)
        assertEquals("reduced", Tokens.autoGlass(8_000, true, false).name)
        assertEquals("off", Tokens.autoGlass(8_000, false, true).name)
        assertEquals("off", Tokens.autoGlass(1_500, false, false).name)
    }

    companion object {
        /** Contrast of colour [fg] (alpha blended over [bg]) against opaque [bg]. */
        fun contrast(fg: Int, bg: Int): Double {
            val a = ((fg ushr 24) and 0xff) / 255.0
            fun ch(c: Int, s: Int) = (c shr s) and 0xff
            fun blend(s: Int) = ch(fg, s) * a + ch(bg, s) * (1 - a)
            fun lum(r: Double, g: Double, b: Double): Double {
                fun lin(v: Double) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
                return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
            }
            val l1 = lum(blend(16), blend(8), blend(0))
            val l2 = lum(ch(bg, 16).toDouble(), ch(bg, 8).toDouble(), ch(bg, 0).toDouble())
            val (hi, lo) = if (l1 > l2) l1 to l2 else l2 to l1
            return (hi + 0.05) / (lo + 0.05)
        }
    }
}
