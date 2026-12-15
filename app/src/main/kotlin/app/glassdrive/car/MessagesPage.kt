package app.glassdrive.car

import android.view.View
import android.widget.FrameLayout
import app.glassdrive.R
import app.glassdrive.ui.emptyState

/** Message history in the car. Filled in 12e. */
class MessagesPage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    override val view: View = FrameLayout(ctx).apply {
        addView(emptyState(ctx, R.drawable.gd_bell_off, "Keine Nachrichten", "Neue Nachrichten erscheinen hier und kurz als Banner."), FrameLayout.LayoutParams(-1, -1))
    }
}
