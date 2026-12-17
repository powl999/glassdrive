package app.glassdrive.core.notify

/**
 * Rules for notifications in the car, kept free of Android so they can be tested.
 * Privacy first: the default shows app + sender, text only where Paul allowed it, and text while
 * driving only with the explicit setting.
 */
object NotifyRules {
    /** How much of a notification is shown. */
    enum class Shown { APP, SENDER, FULL }

    const val LEVEL_NONE = "none"
    const val LEVEL_SENDER = "sender"
    const val LEVEL_FULL = "full"

    fun shown(level: String, driving: Boolean, textWhileDriving: Boolean): Shown = when (level) {
        LEVEL_NONE -> Shown.APP
        LEVEL_FULL -> if (!driving || textWhileDriving) Shown.FULL else Shown.SENDER
        else -> Shown.SENDER
    }

    /** Facts about one notification, as the listener reads them. */
    data class Facts(
        val own: Boolean,
        val ongoing: Boolean,
        val foregroundService: Boolean,
        val groupSummary: Boolean,
        val media: Boolean,
        val category: String?,
        val importance: Int,
        val hasContent: Boolean,
    )

    /** Categories that are status, not something to read in the car. */
    private val SKIP_CATEGORIES = setOf("progress", "service", "transport", "sys", "status", "navigation", "stopwatch", "location_sharing")

    /** IMPORTANCE_DEFAULT on Android: below that a notification makes no sound and is no message. */
    const val IMPORTANCE_DEFAULT = 3

    /**
     * What kind of message, shown even when the text is hidden (Paul 17.12.: Snapchat, "ob Snaps oder
     * Chats"). Only the kind leaves the text, never words of it. null = no kind for that app.
     */
    fun kind(pkg: String, text: String?): String? {
        if (pkg != "com.snapchat.android") return null
        val t = (text ?: "").replace("Snapchat", "", ignoreCase = true).lowercase()
        return when {
            Regex("\\bsnaps?\\b").containsMatchIn(t) || "\uD83D\uDCF8" in t || "\uD83D\uDCF7" in t -> "Snap"
            "video" in t -> "Snap"
            t.isBlank() -> null
            else -> "Chat"
        }
    }

    fun keep(f: Facts): Boolean =
        !f.own && !f.ongoing && !f.foregroundService && !f.groupSummary && !f.media && f.hasContent &&
            f.category !in SKIP_CATEGORIES && f.importance >= IMPORTANCE_DEFAULT

    /**
     * Banner for a kept notification? Not for updates that ask to alert once, not while Do Not
     * Disturb holds it back, and not for what was already on the phone before the car connected.
     */
    fun banner(isUpdate: Boolean, onlyAlertOnce: Boolean, passesDnd: Boolean, initialLoad: Boolean): Boolean =
        !initialLoad && passesDnd && !(isUpdate && onlyAlertOnce)

    /** Short age for lists: "jetzt", "3 Min", "2 Std", else the clock time given by [clock]. */
    fun age(nowMs: Long, thenMs: Long, clock: (Long) -> String): String {
        val s = (nowMs - thenMs).coerceAtLeast(0) / 1000
        return when {
            s < 60 -> "jetzt"
            s < 3600 -> "${s / 60} Min"
            s < 6 * 3600 -> "${s / 3600} Std"
            else -> clock(thenMs)
        }
    }

    /** Quick replies offered when the app allows a reply: the app's own suggestions first. */
    val QUICK = listOf("Bin unterwegs, melde mich später.", "Bin gleich da.", "Ok 👍", "Ja", "Nein")

    fun replies(appChoices: List<String>, max: Int = 6): List<String> =
        (appChoices.map { it.trim() }.filter { it.isNotEmpty() }.take(3) + QUICK).distinct().take(max)
}
