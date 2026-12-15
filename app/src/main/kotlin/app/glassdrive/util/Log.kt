package app.glassdrive.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * App log: logcat + files/glassdrive.log (rotated at 512 KB, one old file kept).
 *
 * Privacy rule: never pass message text, titles, senders, song names or coordinates in here.
 * Log package names, states and numbers only. [redact] exists for the rare case that a string
 * from outside must be mentioned (it keeps only its length).
 */
object L {
    private const val TAG = "GlassDrive"
    private var file: File? = null
    private val io = Executors.newSingleThreadExecutor { Thread(it, "gd-log").apply { isDaemon = true } }
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)

    fun init(ctx: Context) { file = File(ctx.filesDir, "glassdrive.log") }

    fun i(area: String, msg: String) = write('I', area, msg)
    fun w(area: String, msg: String, t: Throwable? = null) = write('W', area, if (t != null) "$msg: ${t.javaClass.simpleName}: ${t.message}" else msg)
    fun e(area: String, msg: String, t: Throwable? = null) = write('E', area, if (t != null) "$msg: ${t.javaClass.simpleName}: ${t.message}" else msg)

    fun redact(s: CharSequence?): String = if (s == null) "null" else "<${s.length} chars>"

    private fun write(level: Char, area: String, msg: String) {
        when (level) {
            'E' -> android.util.Log.e(TAG, "[$area] $msg")
            'W' -> android.util.Log.w(TAG, "[$area] $msg")
            else -> android.util.Log.i(TAG, "[$area] $msg")
        }
        val f = file ?: return
        val line = "${fmt.format(Date())} $level [$area] $msg\n"
        io.execute {
            runCatching {
                if (f.length() > 512 * 1024) f.renameTo(File(f.parentFile, "glassdrive.old.log"))
                f.appendText(line)
            }
        }
    }
}
