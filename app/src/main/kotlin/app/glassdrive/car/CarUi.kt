package app.glassdrive.car

import android.content.Context
import android.view.View

/** Entry point for the car UI on the virtual display. */
object CarUi {
    /** What the stream shows: "car" = the real UI, "test" = picture test (link measurements), "sample" = design sample. */
    @Volatile var mode = "test"

    fun create(ctx: Context): View = screen(ctx, mode)

    fun screen(ctx: Context, name: String): View = when (name) {
        "sample" -> SampleScreen.create(ctx)
        else -> TestPattern.create(ctx)
    }
}
