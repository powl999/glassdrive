package app.glassdrive.car

import android.content.Context
import android.graphics.drawable.Drawable

/**
 * Liquid-glass icons from Droplet (github.com/teamallgit/Droplet), bundled as res/drawable-nodpi/drop_*.
 * App icons are named after the package (dots to underscores); unknown apps keep their own icon.
 */
object IconPack {
    fun drawable(ctx: Context, name: String): Drawable? {
        val id = ctx.resources.getIdentifier("drop_$name", "drawable", ctx.packageName)
        return if (id == 0) null else ctx.getDrawable(id)
    }

    fun hasPackIcon(ctx: Context, pkg: String): Boolean =
        ctx.resources.getIdentifier("drop_${pkg.lowercase().replace(Regex("[^a-z0-9_]"), "_")}", "drawable", ctx.packageName) != 0

    fun app(ctx: Context, pkg: String): Drawable? =
        drawable(ctx, pkg.lowercase().replace(Regex("[^a-z0-9_]"), "_"))
            ?: runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()
}
