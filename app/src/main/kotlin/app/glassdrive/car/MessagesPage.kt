package app.glassdrive.car

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.GdApp
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.core.notify.NotifyRules
import app.glassdrive.core.notify.NotifyRules.Shown
import app.glassdrive.notify.NotifyHub
import app.glassdrive.notify.NotifyListener
import app.glassdrive.ui.Chip
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassDrawable
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Icon
import app.glassdrive.ui.Label
import app.glassdrive.ui.Segmented
import app.glassdrive.ui.dp
import app.glassdrive.ui.dpf
import app.glassdrive.ui.emptyState
import app.glassdrive.ui.pressable

/**
 * Messages in the car: the list of what is in the phone's notification shade on the left (swipe
 * to remove it, on the phone too), the open message on the right with quick replies, a typed
 * reply when parked, and how much this app may show.
 */
class MessagesPage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    private val settings = GdApp.of(ctx).settings
    private val root = FrameLayout(ctx)
    private var selected: String? = null
    private var chosen: String? = null
    private var scrollToReply = false
    private var confirmAllUntil = 0L
    private val unobserve = ArrayList<() -> Unit>()

    override val view: View = root

    override fun shown() {
        unobserve += NotifyHub.observe { NotifyHub.markSeen(); build() }
        var wasDriving = CarState.driving
        unobserve += CarState.observe {
            if (CarState.driving != wasDriving) {
                wasDriving = CarState.driving
                if (CarState.driving) shell.closeSheet()   // keyboard only while parked
                build()
            }
        }
        NotifyHub.markSeen()
        build()
    }

    override fun hidden() { unobserve.forEach { it() }; unobserve.clear() }

    fun select(key: String, reply: Boolean) {
        selected = key; chosen = null; scrollToReply = reply
        build()
    }

    // ------------------------------------------------------------------ layout

    private fun build() {
        root.removeAllViews()
        if (!NotifyHub.hasAccess(ctx)) {
            root.addView(emptyState(ctx, R.drawable.gd_bell_off, "Kein Zugriff auf Benachrichtigungen",
                "Auf dem Handy GlassDrive öffnen und „Benachrichtigungen“ freigeben. Nachrichten bleiben auf Handy und Radio."), FrameLayout.LayoutParams(-1, -1))
            return
        }
        if (!NotifyHub.connected) runCatching { NotificationListenerService.requestRebind(ComponentName(ctx, NotifyListener::class.java)) }
        val msgs = NotifyHub.all
        if (msgs.isEmpty()) {
            root.addView(emptyState(ctx, R.drawable.gd_bell_off, "Keine Nachrichten", "Neue Nachrichten erscheinen hier und kurz als Banner."), FrameLayout.LayoutParams(-1, -1))
            return
        }
        val m = msgs.firstOrNull { it.key == selected } ?: msgs.first()
        selected = m.key
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
            setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        }
        row.addView(listPane(msgs), LinearLayout.LayoutParams(0, -1, 0.44f).apply { rightMargin = ctx.dp(Space.M) })
        row.addView(detailPane(m), LinearLayout.LayoutParams(0, -1, 0.56f))
        root.addView(row, FrameLayout.LayoutParams(-1, -1))
    }

    private fun listPane(msgs: List<NotifyHub.Msg>): View {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Label(ctx, Tokens.Type.TITLE).apply { text = "Nachrichten" }, LinearLayout.LayoutParams(0, -2, 1f))
        val confirming = System.currentTimeMillis() < confirmAllUntil
        head.addView(GlassButton(ctx, R.drawable.gd_trash, if (confirming) "Wirklich alle?" else "Alle", if (confirming) GlassButton.Style.PRIMARY else GlassButton.Style.QUIET) {
            if (System.currentTimeMillis() < confirmAllUntil) { confirmAllUntil = 0; NotifyHub.dismissAll() }
            else { confirmAllUntil = System.currentTimeMillis() + 4_000; build(); root.postDelayed({ if (System.currentTimeMillis() >= confirmAllUntil) build() }, 4_100) }
        })
        col.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.S) })
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        for (m in msgs) list.addView(listRow(m), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.XS) })
        col.addView(ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false
            addView(list)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        return col
    }

    private fun listRow(m: NotifyHub.Msg): View {
        val shown = shownFor(ctx, m)
        val glass = GlassDrawable(ctx.dpf(Tokens.Radius.M), ctx.resources.displayMetrics.density, GlassDrawable.Tone.CLEAR, true)
        glass.selected = m.key == selected
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(Tokens.Touch.MAIN)
            setPadding(ctx.dp(Space.S), ctx.dp(Space.S), ctx.dp(Space.M), ctx.dp(Space.S))
            background = glass
        }
        r.addView(MsgAvatar(ctx, 48).apply { set(m, shown) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.M) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(Label(ctx, Tokens.Type.LABEL).oneLine().apply { text = headline(m, shown) })
        texts.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine().apply { text = preview(m, shown) })
        r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.TERTIARY).apply { text = age(ctx, m.time) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ctx.dp(Space.S) })
        r.pressable(glass) { select(m.key, reply = false) }
        return SwipeAway(ctx) { NotifyHub.dismiss(m.key) }.apply { addView(r, FrameLayout.LayoutParams(-1, -2)) }
    }

    private fun detailPane(m: NotifyHub.Msg): View {
        val shown = shownFor(ctx, m)
        val level = settings.notifyLevel(m.pkg)
        val panel = GlassPanel(ctx, Tokens.Radius.XL)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L))
        }
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(col) }
        panel.addView(scroll)

        // who
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(MsgAvatar(ctx, 64).apply { set(m, shown) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.M) })
        val who = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        who.addView(Label(ctx, Tokens.Type.HEADLINE).oneLine().apply { text = headline(m, shown) })
        who.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine().apply { text = "${m.app} · ${age(ctx, m.time)}" })
        head.addView(who, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(head, lp(Space.L))

        // what
        when (shown) {
            Shown.FULL -> {
                val lines = m.lines.ifEmpty { listOf(NotifyHub.Line(null, m.text ?: "")) }.takeLast(4)
                for (l in lines) {
                    if (l.sender != null && (lines.size > 1 || l.sender != m.title)) col.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine().apply { text = l.sender }, lp(Space.XXS))
                    col.addView(Label(ctx, Tokens.Type.BODY).apply { text = l.text; maxLines = 5; ellipsize = TextUtils.TruncateAt.END }, lp(Space.M))
                }
            }
            else -> {
                val why = when {
                    shown == Shown.APP -> "Inhalt ausgeblendet (Einstellung für ${m.app})"
                    level == NotifyRules.LEVEL_FULL -> "Text nur im Stand sichtbar"
                    else -> "Text ausgeblendet – unten „Mit Text“ wählen"
                }
                NotifyRules.kind(m.pkg, m.text)?.let { k -> col.addView(Label(ctx, Tokens.Type.HEADLINE).apply { text = k }, lp(Space.S)) }
                col.addView(note(R.drawable.gd_lock, why), lp(Space.L))
            }
        }

        // reply
        if (shown != Shown.APP) {
            if (m.canReply) {
                col.addView(Label(ctx, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { text = "ANTWORTEN" }, lp(Space.S))
                val flow = FlowLayout(ctx)
                for (r in NotifyRules.replies(m.choices)) {
                    flow.addView(Chip(ctx, r) { chosen = if (chosen == r) null else r; build() }.apply { selectedState = r == chosen })
                }
                col.addView(flow, lp(Space.M))
                val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                chosen?.let { c ->
                    actions.addView(GlassButton(ctx, R.drawable.gd_send, "Senden", GlassButton.Style.PRIMARY) { send(m, c, fromChoice = c in m.choices) },
                        LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.S) })
                }
                actions.addView(GlassButton(ctx, R.drawable.gd_keyboard, "Eigene Antwort", GlassButton.Style.SECONDARY) {
                    if (CarState.driving) shell.hint("Tippen nur im Stand", R.drawable.gd_lock)
                    else shell.openSheet(CarKeyboard(ctx, headline(m, shown)) { t -> shell.closeSheet(); send(m, t, fromChoice = false) }, 0.72f)
                })
                col.addView(actions, lp(Space.L))
            } else col.addView(note(R.drawable.gd_info, "${m.app} bietet keine Antwort an"), lp(Space.L))
        }

        // manage
        val manage = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        if (m.markRead != null) manage.addView(GlassButton(ctx, R.drawable.gd_check, "Gelesen", GlassButton.Style.SECONDARY) {
            if (NotifyHub.markRead(ctx, m.key)) shell.hint("Als gelesen markiert", R.drawable.gd_check)
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.S) })
        manage.addView(GlassButton(ctx, R.drawable.gd_trash, "Entfernen", GlassButton.Style.SECONDARY) { NotifyHub.dismiss(m.key) })
        // Paul 17.12.: "über Nachrichten die Apps direkt öffnen" - the chat itself, in the app pane
        if (ctx.packageManager.getLaunchIntentForPackage(m.pkg) != null) manage.addView(GlassButton(ctx, R.drawable.gd_mirror, "In ${m.app} öffnen", GlassButton.Style.SECONDARY) { shell.openFromMessage(m.pkg, m.open) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ctx.dp(Space.S) })
        col.addView(manage, lp(Space.L))

        col.addView(Label(ctx, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { text = "INHALT VON ${m.app.uppercase()}" }, lp(Space.XS))
        col.addView(Segmented(ctx, listOf(NotifyRules.LEVEL_NONE to "Nur Hinweis", NotifyRules.LEVEL_SENDER to "App + Absender", NotifyRules.LEVEL_FULL to "Mit Text"), level) {
            settings.setNotifyLevel(m.pkg, it); build()
        }, LinearLayout.LayoutParams(-2, -2))

        if (scrollToReply) { scrollToReply = false; scroll.post { scroll.smoothScrollTo(0, col.height) } }
        return panel
    }

    private fun send(m: NotifyHub.Msg, text: String, fromChoice: Boolean) {
        chosen = null
        if (NotifyHub.reply(ctx, m.key, text, fromChoice)) shell.hint("Antwort an ${headline(m, shownFor(ctx, m))} gesendet", R.drawable.gd_check)
        else shell.hint("Senden nicht möglich", R.drawable.gd_error)
        build()
    }

    private fun note(icon: Int, text: String): View {
        val r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(Icon(ctx, icon, Tokens.IconSize.S, Label.Role.SECONDARY), LinearLayout.LayoutParams(ctx.dp(Tokens.IconSize.S), ctx.dp(Tokens.IconSize.S)).apply { rightMargin = ctx.dp(Space.S) })
        r.addView(Label(ctx, Tokens.Type.BODY, Label.Role.SECONDARY).apply { this.text = text }, LinearLayout.LayoutParams(0, -2, 1f))
        return r
    }

    private fun lp(bottom: Int) = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(bottom) }

}
