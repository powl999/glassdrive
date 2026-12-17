package app.glassdrive.car

import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.GdApp
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.link.Status
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.ListRow
import app.glassdrive.ui.Segmented
import app.glassdrive.ui.Theme
import app.glassdrive.ui.Toggle
import app.glassdrive.ui.dp

/** Settings in the car: look, hidden apps, message defaults, and what the link is doing. */
class CarSettingsPage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    private val settings = GdApp.of(ctx).settings
    private val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.XL)) }

    override val view: View = ScrollView(ctx).apply {
        isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false
        addView(col)
    }

    override fun shown() = build()

    private fun build() {
        col.removeAllViews()
        col.addView(Label(ctx, Tokens.Type.TITLE).apply { text = "Einstellungen" }, lp(Space.M))
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        val left = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val right = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ctx.dp(Space.M) })
        row.addView(right, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row)

        left.addView(panel("Darstellung") { c ->
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Hell / Dunkel" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("auto" to "Auto", "light" to "Hell", "dark" to "Dunkel"), settings.theme) { settings.theme = it; Theme.refresh(ctx) }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Glas-Effekte" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("auto" to "Auto", "off" to "Aus", "reduced" to "Reduziert", "full" to "Voll"), settings.effects) { settings.effects = it; Theme.refresh(ctx) }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Musik-Karte" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("left" to "Links", "right" to "Rechts"), settings.mediaSide) { settings.mediaSide = it }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Breite der Seitenspalte" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("s" to "Schmal", "m" to "Normal", "l" to "Breit"), settings.sideSize) { settings.sideSize = it }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Apps öffnen" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("split" to "Neben der Karte", "full" to "Vollbild"), settings.appLayout) { settings.appLayout = it }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Tippen auf die Musik-Karte" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("split" to "App neben Karte", "page" to "Musik-Seite"), settings.musicTap) { settings.musicTap = it }))
            c.addView(h(Segmented(ctx, listOf("on" to "Musik startet und stoppt mit dem Radio", "off" to "Aus"), if (app.glassdrive.media.MusicAuto.enabled(ctx)) "on" else "off") { app.glassdrive.media.MusicAuto.setEnabled(ctx, it == "on") }))
            c.addView(h(Segmented(ctx, listOf("on" to "Ton über GlassDrive (WLAN)", "off" to "Ton über Bluetooth"), if (app.glassdrive.audio.AudioLink.enabled(ctx)) "on" else "off") { app.glassdrive.audio.AudioLink.setEnabled(ctx, it == "on") }))
        }, lp(Space.M))

        left.addView(panel("Nachrichten") { c ->
            c.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = "Standard für alle Apps. Einzelne Apps: unten in der geöffneten Nachricht." }, lp(Space.S))
            c.addView(h(Segmented(ctx, listOf("none" to "Nur Hinweis", "sender" to "App + Absender", "full" to "Mit Text"), settings.notifyDefault) { settings.notifyDefault = it }), lp(Space.S))
            val t = Toggle(ctx, settings.textWhileDriving) { v ->
                if (v && CarState.driving) { shell.hint("Nur im Stand umstellbar", R.drawable.gd_lock); build(); return@Toggle }
                settings.textWhileDriving = v
            }
            c.addView(ListRow(ctx, R.drawable.gd_message_text, "Text auch während der Fahrt", "sonst nur im Stand", t))
        }, lp(Space.M))

        // Paul 17.12.: "warum ist das Aussehen so wenig einstellbar"
        right.addView(panel("Aussehen") { c ->
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Akzentfarbe" }, lp(Space.XS))
            val names = mapOf("blue" to "Blau", "teal" to "Türkis", "green" to "Grün", "purple" to "Lila", "orange" to "Orange", "pink" to "Rosa")
            c.addView(h(Segmented(ctx, Theme.ACCENTS.keys.map { it to names.getValue(it) }, settings.accent) { settings.accent = it; Theme.refresh(ctx); build() }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Uhr" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("big" to "Groß", "small" to "Klein"), if (settings.clockBig) "big" else "small") { settings.clockBig = it == "big" }), lp(Space.S))
            c.addView(ListRow(ctx, R.drawable.gd_sun, "Wetter unter der Uhr", null, Toggle(ctx, settings.showWeather) { settings.showWeather = it }))
            c.addView(ListRow(ctx, R.drawable.gd_clock, "Datum unter der Uhr", null, Toggle(ctx, settings.showDate) { settings.showDate = it }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Sprachassistent (Mikro-Knopf)" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("google" to "Google / Gemini", "claude" to "Claude"), settings.assistant) { settings.assistant = it }), lp(Space.M))
            c.addView(Label(ctx, Tokens.Type.LABEL).apply { text = "Musik-Karte auf der Startseite" }, lp(Space.XS))
            c.addView(h(Segmented(ctx, listOf("on" to "Neben der Karte", "off" to "Nur Karte"), settings.homeCard) { settings.homeCard = it }))
        }, lp(Space.M))

        right.addView(panel("Ausgeblendete Apps") { c ->
            val hidden = GridEntries.hiddenEntries(ctx, shell)
            if (hidden.isEmpty()) c.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = "Keine. Ausblenden: Kachel auf der Startseite lange drücken." })
            for (e in hidden) c.addView(ListRow(ctx, R.drawable.gd_hidden, e.label, null,
                GlassButton(ctx, R.drawable.gd_visible, "Zeigen", GlassButton.Style.QUIET) { settings.hidden = settings.hidden - e.id; build() }))
        }, lp(Space.M))

        right.addView(panel("Verbindung") { c ->
            val s = Status.session; val sc = Status.screen
            val lines = buildList {
                add("Radio: ${CarState.radioName.ifEmpty { "–" }}")
                if (s != null) add("Weg: ${s.kind}")
                if (sc != null) {
                    add("Bild: ${sc.profile.width}×${sc.profile.height}, ${sc.profile.dpi} dpi, ${sc.profile.fps} fps")
                    add("Encoder: ${sc.encoderName}${if (sc.lowLatency) " (low latency)" else ""} · ${sc.rate.kbps} kbit/s")
                }
                if (CarState.decoder.isNotEmpty()) add("Decoder im Radio: ${CarState.decoder}")
                if (s != null) { val r = s.rtt.median(); if (!r.isNaN()) add("Ping: ${"%.0f".format(r)} ms · verworfen: ${s.framesDropped}") }
                add("Fahrt: ${if (!CarState.drivingKnown) "unbekannt (gilt als Fahrt)" else if (CarState.driving) "ja" else "Stand"}")
            }
            c.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = lines.joinToString("\n"); fontFeatureSettings = "tnum" })
        })
    }

    private fun panel(title: String, fill: (LinearLayout) -> Unit): View {
        val p = GlassPanel(ctx, Tokens.Radius.L)
        val c = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.L), ctx.dp(Space.M), ctx.dp(Space.L), ctx.dp(Space.L)) }
        c.addView(Label(ctx, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { text = title.uppercase() }, lp(Space.S))
        fill(c)
        p.addView(c)
        return p
    }

    private fun h(v: View) = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipChildren = false; clipToPadding = false; addView(v) }
    private fun lp(bottom: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(bottom) }
}
