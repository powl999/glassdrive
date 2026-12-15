package app.glassdrive.car

import android.content.Context
import android.view.KeyEvent
import app.glassdrive.core.wire.GdWire
import app.glassdrive.util.L

/**
 * What the radio tells us about the car: driving or parked, day or night, which radio, whether
 * the GlassDrive picture is on screen. Main thread only.
 */
object CarState {
    var radioName = ""; private set
    var radioSdk = 0; private set
    var decoder = ""; private set
    /** Car is moving (from the radio: GPS/OBD speed). Unknown = treat as driving for safety. */
    var driving = true; private set
    var drivingKnown = false; private set
    /** Night from the radio (sun position / headlights); null = not sent, follow the clock. */
    var night: Boolean? = null; private set
    var visible = true

    private val listeners = mutableListOf<() -> Unit>()
    private val keyHandlers = mutableListOf<(Int, Int) -> Boolean>()

    fun observe(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    /** Key handlers get (keyCode, action); the first returning true consumes the key. */
    fun onKeys(h: (Int, Int) -> Boolean): () -> Unit { keyHandlers += h; return { keyHandlers -= h } }

    fun onRadio(hello: Map<String, String>) {
        radioName = hello["name"] ?: "Radio"
        radioSdk = hello["sdk"]?.toIntOrNull() ?: 0
        decoder = hello["dec"] ?: ""
        hello["driving"]?.let { driving = it == "1"; drivingKnown = true }
        hello["night"]?.let { night = it == "1" }
        visible = hello["visible"] != "0"
        changed()
    }

    fun onControl(m: Map<String, String>) {
        if (m["t"] != "state") return
        m["driving"]?.let { driving = it == "1"; drivingKnown = true }
        m["night"]?.let { night = if (it == "") null else it == "1" }
        changed()
    }

    fun onKey(ctx: Context, code: Int, action: Int) {
        L.i("keys", "radio key $code action $action")
        for (h in keyHandlers.toList()) if (h(code, action)) return
        if (action == GdWire.KEY_UP && code == KeyEvent.KEYCODE_BACK) L.i("keys", "back not handled")
    }

    /** For tests and the phone preview. */
    fun setDriving(d: Boolean) { driving = d; drivingKnown = true; changed() }
    fun setNight(n: Boolean?) { night = n; changed() }

    private fun changed() = listeners.toList().forEach { it() }
}
