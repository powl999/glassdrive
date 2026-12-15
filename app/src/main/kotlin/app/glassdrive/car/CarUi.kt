package app.glassdrive.car

import android.content.Context
import android.view.View

/** Entry point for the car UI on the virtual display. */
object CarUi {
    /** Which screen the stream shows: "test" = picture test (12a), otherwise the real UI. */
    @Volatile var mode = "test"

    fun create(ctx: Context): View = when (mode) {
        else -> TestPattern.create(ctx)
    }
}
