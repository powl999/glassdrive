package app.glassdrive.phone

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import app.glassdrive.BuildConfig
import app.glassdrive.GdApp
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.core.wire.PairCode
import app.glassdrive.link.DongleService
import app.glassdrive.link.Status
import app.glassdrive.link.StreamService
import app.glassdrive.ui.Backdrop
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Icon
import app.glassdrive.ui.Label
import app.glassdrive.ui.ListRow
import app.glassdrive.ui.Segmented
import app.glassdrive.ui.Theme
import app.glassdrive.ui.Toggle
import app.glassdrive.ui.dp

/**
 * The phone screen: link status with diagnostics, pairing with the radio, auto start, the
 * permissions (each explained, with a button to the right system page), the look in the car and
 * the message defaults. Same glass building blocks as in the car, in the phone's light/dark mode.
 */
class MainActivity : Activity() {
    private val settings by lazy { GdApp.of(this).settings }
    private val main = Handler(Looper.getMainLooper())
    private var unobserve: (() -> Unit)? = null

    private lateinit var stateLabel: Label
    private lateinit var detailLabel: Label
    private lateinit var diagLabel: Label
    private lateinit var linkButton: GlassButton
    private lateinit var permBox: LinearLayout
    private lateinit var autoBox: LinearLayout
    private lateinit var lanBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.refreshPhone(this)
        setContentView(build())
    }

    override fun onStart() {
        super.onStart()
        unobserve = Status.observe { renderStatus() }
        renderAuto()
        main.post(ticker)
    }

    override fun onResume() { super.onResume(); renderPermissions() }

    override fun onStop() {
        unobserve?.invoke(); unobserve = null
        main.removeCallbacks(ticker)
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderPermissions()
    }

    private val ticker = object : Runnable {
        override fun run() { renderStatus(); main.postDelayed(this, 1_000) }
    }

    // ------------------------------------------------------------------ layout

    private fun build(): View {
        val root = Backdrop(this)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(Space.M), dp(Space.M), dp(Space.M), dp(Space.XL)) }
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            scroll.setPadding(b.left, b.top, b.right, b.bottom)
            ins
        }

        col.addView(Label(this, Tokens.Type.TITLE).apply { text = "GlassDrive" }, lp(bottom = Space.XXS))
        col.addView(Label(this, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = "Dein Handy als Bild im Auto" }, lp(bottom = Space.L))

        col.addView(panel("Verbindung") { c ->
            stateLabel = Label(this, Tokens.Type.HEADLINE).also { c.addView(it) }
            detailLabel = Label(this, Tokens.Type.CAPTION, Label.Role.SECONDARY).also { c.addView(it, lp(bottom = Space.S)) }
            diagLabel = Label(this, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { fontFeatureSettings = "tnum" }.also { c.addView(it, lp(bottom = Space.M)) }
            linkButton = GlassButton(this, R.drawable.gd_power, "Starten", GlassButton.Style.PRIMARY) { toggleLink() }
            c.addView(linkButton, lp(wrap = true))
        }, lp(bottom = Space.M))

        col.addView(panel("Radio") { c ->
            c.addView(caption("Kopplungscode von der GlassDrive-Seite der Radio-App. Nur einmal nötig."), lp(bottom = Space.S))
            c.addView(codeField(), lp(bottom = Space.M))
            c.addView(Label(this, Tokens.Type.LABEL).apply { text = "Weg" }, lp(bottom = Space.XS))
            c.addView(hScroll(Segmented(this, listOf("auto" to "Automatisch", "p2p" to "Wi-Fi Direct", "usb" to "USB", "lan" to "WLAN"), settings.transport) {
                settings.transport = it; lanBox.visibility = if (it == "lan") View.VISIBLE else View.GONE
            }), lp(bottom = Space.XS))
            c.addView(caption("Automatisch: USB-Kabel, wenn eingesteckt, sonst Wi-Fi Direct. Dein normales WLAN bleibt dabei frei."), lp(bottom = Space.S))
            lanBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = if (settings.transport == "lan") View.VISIBLE else View.GONE
                addView(caption("Adresse des Radios. Zum Testen: 127.0.0.1 über adb."), lp(bottom = Space.XS))
                addView(PhoneSetup.field(this@MainActivity, settings.lanHost, "z. B. 192.168.49.1", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { settings.lanHost = it.trim() })
            }
            c.addView(lanBox)
        }, lp(bottom = Space.M))

        col.addView(panel("Dongle-Modus") { c ->
            c.addView(caption("Der Carlinkit-Dongle am Radio ersetzt dann kabelloses Android Auto: GlassDrive läuft über den Dongle (Handy → Dongle → Radio). Wi-Fi Direct ist dabei aus – der Dongle belegt das Handy-WLAN."), lp(bottom = Space.S))
            c.addView(ListRow(this, R.drawable.gd_car, "Über Dongle verbinden", "Ersetzt Wireless Android Auto am Radio",
                Toggle(this, settings.dongleMode) { onDongleToggle(it) }))
        }, lp(bottom = Space.M))

        col.addView(panel("Automatisch starten") { c ->
            c.addView(ListRow(this, R.drawable.gd_car, "Im Auto von selbst verbinden", "wenn das Radio per Bluetooth da ist",
                Toggle(this, settings.autoStart) { settings.autoStart = it }))
            autoBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(autoBox)
        }, lp(bottom = Space.M))

        col.addView(panel("Berechtigungen") { c ->
            permBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(permBox)
        }, lp(bottom = Space.M))

        col.addView(panel("Darstellung im Auto") { c ->
            c.addView(Label(this, Tokens.Type.LABEL).apply { text = "Hell / Dunkel" }, lp(bottom = Space.XS))
            c.addView(hScroll(Segmented(this, listOf("auto" to "Automatisch", "light" to "Hell", "dark" to "Dunkel"), settings.theme) {
                settings.theme = it; Theme.refresh(applicationContext)
            }), lp(bottom = Space.XS))
            c.addView(caption("Automatisch: nach dem Lichtsignal des Radios, sonst nach Uhrzeit."), lp(bottom = Space.M))
            c.addView(Label(this, Tokens.Type.LABEL).apply { text = "Glas-Effekte" }, lp(bottom = Space.XS))
            c.addView(hScroll(Segmented(this, listOf("auto" to "Automatisch", "off" to "Aus", "reduced" to "Reduziert", "full" to "Voll"), settings.effects) {
                settings.effects = it; Theme.refresh(applicationContext)
            }), lp(bottom = Space.XS))
            c.addView(caption("Automatisch: weniger Effekte bei Stromsparen oder wenn das Handy heiß wird."))
        }, lp(bottom = Space.M))

        col.addView(panel("Nachrichten im Auto") { c ->
            c.addView(caption("Was ein Banner zeigt (für jede App einzeln umstellbar). Inhalte bleiben auf Handy und Radio und landen nie im Protokoll."), lp(bottom = Space.S))
            c.addView(hScroll(Segmented(this, listOf("none" to "Nur Hinweis", "sender" to "App + Absender", "full" to "Mit Text"), settings.notifyDefault) {
                settings.notifyDefault = it
            }), lp(bottom = Space.S))
            c.addView(ListRow(this, R.drawable.gd_message_text, "Text auch während der Fahrt", "sonst nur im Stand",
                Toggle(this, settings.textWhileDriving) { settings.textWhileDriving = it }))
        }, lp(bottom = Space.L))

        col.addView(Label(this, Tokens.Type.MICRO, Label.Role.TERTIARY).apply {
            text = "GlassDrive ${BuildConfig.VERSION_NAME} · privat, ohne Cloud"; gravity = Gravity.CENTER
        }, lp())
        return root
    }

    private fun caption(t: String) = Label(this, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = t }

    private fun panel(title: String, fill: (LinearLayout) -> Unit): View {
        val p = GlassPanel(this, Tokens.Radius.L)
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(Space.M), dp(Space.M), dp(Space.M), dp(Space.M)) }
        c.addView(Label(this, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { text = title.uppercase() }, lp(bottom = Space.S))
        fill(c)
        p.addView(c)
        return p
    }

    private fun hScroll(v: View) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false; clipChildren = false
        addView(v)
    }

    private fun lp(bottom: Int = 0, wrap: Boolean = false) = LinearLayout.LayoutParams(if (wrap) -2 else -1, -2).apply { bottomMargin = dp(bottom) }

    private fun codeField() = PhoneSetup.field(this, if (settings.pairCode.isEmpty()) "" else PairCode.display(settings.pairCode), "XXXX-XXXX-XXXX",
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) { raw ->
        val c = PairCode.normalize(raw)
        if (PairCode.isValid(c) && c != settings.pairCode) settings.pairCode = c
        if (c.isEmpty() && settings.pairCode.isNotEmpty()) settings.pairCode = ""
    }.apply {
        filters = arrayOf(InputFilter.LengthFilter(14))
        fontFeatureSettings = "tnum"
        letterSpacing = 0.08f
    }

    // ------------------------------------------------------------------ status

    /** Dongle-Modus-Schalter: der GdWire-Weg muss aus sein (er teilt sich das Handy-WLAN mit dem
     *  Dongle), den Google-AA-Ausschalter macht der Service beim Start (Shizuku-Guard). */
    private fun onDongleToggle(on: Boolean) {
        settings.dongleMode = on
        if (on) {
            StreamService.stop(this)
            DongleService.start(this)
        } else {
            DongleService.stop(this)
            DongleService.applyGoogleAa(this, false)   // Google AA zurückgeben
        }
    }

    private fun toggleLink() {
        if (settings.dongleMode) {
            if (Status.state == Status.State.IDLE) DongleService.start(this) else DongleService.stop(this)
            return
        }
        if (Status.state == Status.State.IDLE) {
            if (settings.pairCode.isEmpty() && settings.transport != "lan") { detailLabel.text = "Erst den Kopplungscode vom Radio eintragen."; return }
            StreamService.start(this, "app")
        } else StreamService.stop(this)
    }

    private fun renderStatus() {
        if (!::stateLabel.isInitialized) return
        val st = Status.state
        stateLabel.text = when (st) {
            Status.State.IDLE -> "Aus"
            Status.State.CONNECTING -> "Verbindet …"
            Status.State.HANDSHAKE -> "Anmeldung …"
            Status.State.STREAMING -> "Verbunden"
            Status.State.WAITING -> "Wartet auf das Radio"
        }
        val retry = Status.retryInMs
        detailLabel.text = buildString {
            append(Status.detail.ifEmpty { if (st == Status.State.IDLE) "Startet im Auto von selbst, wenn eingerichtet." else "" })
            if (st == Status.State.WAITING && retry > 0) append(" · neuer Versuch in ${(retry + 999) / 1000} s")
        }
        val s = Status.session; val sc = Status.screen
        diagLabel.visibility = if (s != null && sc != null) View.VISIBLE else View.GONE
        if (s != null && sc != null) {
            val rtt = s.rtt.median()
            diagLabel.text = "${s.kind} · ${sc.profile.width}×${sc.profile.height}, ${sc.profile.dpi} dpi\n" +
                "Encoder ${sc.encoderName}${if (sc.lowLatency) " (low latency)" else ""}\n" +
                "Ziel ${sc.rate.kbps} kbit/s · ${s.framesSent} Bilder · ${s.framesDropped} verworfen" +
                (if (rtt.isNaN()) "" else " · Ping ${"%.0f".format(rtt)} ms")
        }
        linkButton.labelView?.text = if (st != Status.State.IDLE) "Trennen" else "Starten"
    }

    // ------------------------------------------------------------------ auto start + permissions

    private fun renderAuto() {
        autoBox.removeAllViews()
        val a = RadioPairing.current(this)
        if (a == null) {
            autoBox.addView(caption("Wähle einmal das Bluetooth des Radios aus. Dann meldet Android GlassDrive, sobald du im Auto sitzt, auch wenn die App geschlossen ist."), lp(bottom = Space.S))
            autoBox.addView(GlassButton(this, R.drawable.gd_bluetooth, "Radio auswählen") {
                RadioPairing.associate(this) { name -> main.post { renderAuto(); if (name == null) Toast.makeText(this, "Nicht verbunden.", Toast.LENGTH_SHORT).show() } }
            }, lp(wrap = true))
        } else {
            val name = a.displayName?.toString() ?: a.deviceMacAddress?.toString() ?: "Radio"
            autoBox.addView(ListRow(this, R.drawable.gd_bluetooth, name, "startet GlassDrive automatisch",
                GlassButton(this, null, "Entfernen", GlassButton.Style.QUIET) { RadioPairing.forget(this); renderAuto() }))
        }
    }

    private fun renderPermissions() {
        if (!::permBox.isInitialized) return
        permBox.removeAllViews()
        for (p in PhoneSetup.perms(this)) {
            val trailing: View = if (p.ok) Icon(this, R.drawable.gd_ok, Tokens.IconSize.M, Label.Role.ACCENT)
            else GlassButton(this, null, "Einrichten", GlassButton.Style.PRIMARY) { p.fix() }
            val row = ListRow(this, p.icon, p.title, if (p.ok) "erteilt" else p.why, trailing)
            row.subtitleView?.apply { maxLines = 4; isSingleLine = false; ellipsize = null }
            permBox.addView(row)
        }
    }
}
