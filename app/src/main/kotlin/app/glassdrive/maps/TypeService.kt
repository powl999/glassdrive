package app.glassdrive.maps

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import app.glassdrive.util.L

/**
 * Types into apps on the car displays (Paul 17.12.: "ich brauche ein Keyboard"). Gboard does not
 * come up there and raw key events do not reach text fields, so GlassDrive's car keyboard hands its
 * text to this service, which sets it into the focused field of that display. It reads no events
 * and acts only on [type]; never logs the text.
 */
class TypeService : AccessibilityService() {
    override fun onServiceConnected() { instance = this; L.i("type", "ready") }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    private fun typeOn(displayId: Int, text: String): Boolean {
        val all = windowsOnAllDisplays
        val windows = all.get(displayId).orEmpty()
        L.i("type", "display $displayId: ${windows.size} windows (displays with windows: ${(0 until all.size()).map { all.keyAt(it) }})")
        windows.forEach { w -> val r = w.root; L.i("type", "window root=${r != null} nodes=${r?.let(::count) ?: 0} setText=${r?.let(::firstSettable) != null}") }
        val field = windows.firstNotNullOfOrNull { w -> w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            ?: windows.firstNotNullOfOrNull { w -> w.root?.let(::firstEditable) }
            ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val ok = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        // search fields start the search on enter
        if (ok) field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        return ok
    }

    private fun count(n: AccessibilityNodeInfo): Int { var c = 1; for (i in 0 until n.childCount) n.getChild(i)?.let { c += count(it) }; return c }

    private fun firstSettable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }) return n
        for (i in 0 until n.childCount) n.getChild(i)?.let(::firstSettable)?.let { return it }
        return null
    }

    private fun firstEditable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.isEditable || n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }) return n
        for (i in 0 until n.childCount) n.getChild(i)?.let(::firstEditable)?.let { return it }
        return null
    }

    private fun hasLabel(n: AccessibilityNodeInfo, words: Set<String>, depth: Int): Boolean {
        if ((n.text?.toString() ?: n.contentDescription?.toString())?.trim() in words) return true
        if (depth > 40) return false
        for (i in 0 until n.childCount) n.getChild(i)?.let { if (hasLabel(it, words, depth + 1)) return true }
        return false
    }

    companion object {
        @Volatile private var instance: TypeService? = null
        val ready get() = instance != null

        /** Is a view labelled with one of [words] on that display? null: service off (Maps crop). */
        fun hasLabel(displayId: Int, words: Set<String>): Boolean? {
            val s = instance ?: return null
            return runCatching { s.windowsOnAllDisplays.get(displayId).orEmpty().any { w -> w.root?.let { s.hasLabel(it, words, 0) } == true } }.getOrNull()
        }

        /** false: service off or no text field on that display. */
        fun type(displayId: Int, text: String): Boolean =
            runCatching { instance?.typeOn(displayId, text) ?: false }.getOrElse { L.w("type", "failed: ${it.javaClass.simpleName}"); false }
    }
}
