package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import app.glassdrive.media.MediaHub
import app.glassdrive.ui.Theme

/** Entry point for the car UI on the virtual display. */
object CarUi {
    /** What the stream shows: "car" = the real UI, "test" = picture test (link measurements), "sample" = design sample. */
    @Volatile var mode = "car"

    fun create(ctx: Context): View = screen(ctx, mode)

    /** name: car | car:<page> | sample | test */
    fun screen(ctx: Context, name: String): View = when {
        name == "sample" -> SampleScreen.create(ctx)
        name == "test" -> TestPattern.create(ctx)
        else -> CarRoot(ctx, name.substringAfter(':', CarShell.lastPage))
    }
}

/**
 * Holds the shell; rebuilds it when light/dark or the effect level changes (rare, and a clean
 * rebuild is simpler and cheaper than recolouring every view). Keeps Theme in step with the car.
 */
@SuppressLint("ViewConstructor")
class CarRoot(ctx: Context, private val startPage: String) : FrameLayout(ctx) {
    private val stops = ArrayList<() -> Unit>()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Theme.refresh(context)
        MediaHub.start(context)
        build(startPage)
        stops += Theme.observe { build(CarShell.lastPage) }
        stops += CarState.observe { Theme.refresh(context) }
    }

    override fun onDetachedFromWindow() {
        stops.forEach { it() }; stops.clear()
        super.onDetachedFromWindow()
    }

    private fun build(page: String) {
        removeAllViews()
        // "<page>+banner" (shots only): show the newest message as a banner
        val shell = CarShell(context, page.substringBefore('+'))
        addView(shell, LayoutParams(-1, -1))
        if (page.endsWith("+banner")) shell.post { app.glassdrive.notify.NotifyHub.all.firstOrNull()?.let { shell.showBanner(it) } }
    }
}
