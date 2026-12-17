package app.glassdrive.car

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.maps.MapsHost
import app.glassdrive.maps.MapsView
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.dp
import app.glassdrive.ui.emptyState
import app.glassdrive.util.L

/**
 * The start page, like Android Auto: the map as the big card (12h: Google Maps on its own
 * Shizuku-trusted virtual display, composited into the car screen; Paul approved Shizuku on 16.12).
 * On wide radios [CarShell] puts media and messages beside it. The map itself belongs to the shell
 * (only one map display exists) and moves into the side column when another app is opened.
 */
class DashboardPage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    private val slot = FrameLayout(ctx).apply { clipToOutline = true }

    override val view: View = FrameLayout(ctx).apply {
        setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        val panel = GlassPanel(ctx, Tokens.Radius.XL)
        panel.addView(slot, FrameLayout.LayoutParams(-1, -1))
        addView(panel, FrameLayout.LayoutParams(-1, -1))
    }

    override fun shown() = shell.mapInto(slot)
}

object MapsPage {
    /** The live map, or a calm hint why there is none; [retry] runs after the grant dialog. */
    fun mapOrHint(ctx: Context, pkg: String = MapsHost.MAPS, retry: () -> Unit): View = when {
        ctx.packageManager.getLaunchIntentForPackage(pkg) == null -> hint(ctx, R.drawable.gd_error, "Keine Karte", "Die Navi-App ist auf dem Handy nicht installiert.", null)
        !MapsHost.available -> {
            // Shizuku may run already but has not given us its binder yet: ask for it, map follows
            MapsHost.askBinder(ctx) { android.os.Handler(android.os.Looper.getMainLooper()).post(retry) }
            // the button restarts GlassDrive once: Shizuku only connects apps that start after it
            emptyState(ctx, R.drawable.gd_unlinked, "Shizuku nicht verbunden",
                "Auf dem Handy Shizuku starten, dann hier verbinden. Das Bild ist kurz weg und kommt mit Karte wieder.",
                "Shizuku verbinden" to { MapsHost.restartForBinder(ctx) })
        }
        !MapsHost.permitted -> hint(ctx, R.drawable.gd_lock, "Karte braucht Shizuku", "GlassDrive am Handy erlauben; die Karte erscheint dann von selbst.", retry)
        else -> MapsView(ctx, { L.i("maps", it) }, pkg) { hint(ctx, R.drawable.gd_error, "Karte startet nicht", "Die Navi-App ließ sich nicht starten.", null) }
    }

    private fun hint(ctx: Context, icon: Int, title: String, body: String, retry: (() -> Unit)?): View =
        emptyState(ctx, icon, title, body, if (retry != null) "Shizuku erlauben" to {
            MapsHost.requestPermission()
            retry()
        } else null)
}
