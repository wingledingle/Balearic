package dev.balearic.a11y

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

class Element(val id: Int, val node: AccessibilityNodeInfo, val bounds: Rect, val pkg: String?) {
    val cx get() = bounds.centerX()
    val cy get() = bounds.centerY()
}

/**
 * Compact, LLM-friendly dump of the on-screen accessibility tree.
 * Element ids are only valid until the next snapshot.
 */
object UiTree {
    @Volatile var last: Map<Int, Element> = emptyMap()
        private set

    private const val MAX_ELEMENTS = 400

    /** Retries once if the screen was mid-transition and exposed nothing. */
    fun snapshot(svc: AgentAccessibilityService, all: Boolean = false): String {
        val first = snapshotOnce(svc, all)
        if (last.isNotEmpty()) return first
        Thread.sleep(600)
        return snapshotOnce(svc, all)
    }

    private fun snapshotOnce(svc: AgentAccessibilityService, all: Boolean): String {
        val sb = StringBuilder()
        val map = LinkedHashMap<Int, Element>()
        var counter = 0
        var truncated = false

        val windows = runCatching { svc.windows }.getOrNull().orEmpty().sortedByDescending { it.layer }
        val roots: List<Pair<String, AccessibilityNodeInfo?>> =
            if (windows.isEmpty()) listOf("active window" to svc.rootInActiveWindow)
            else windows.filter { w -> all || keepWindow(svc, w) }.map { w -> describeWindow(w) to w.root }

        for ((title, root) in roots) {
            if (root == null) continue
            sb.append("== ").append(title).append(" pkg=").append(root.packageName).append(" ==\n")
            fun walk(n: AccessibilityNodeInfo, depth: Int) {
                if (counter >= MAX_ELEMENTS) { truncated = true; return }
                if (!n.isVisibleToUser) return
                val include = all || interesting(n)
                var d = depth
                if (include) {
                    counter++
                    val r = Rect().also { n.getBoundsInScreen(it) }
                    map[counter] = Element(counter, n, r, n.packageName?.toString())
                    sb.append("  ".repeat(depth)).append(line(counter, n, r)).append('\n')
                    d = depth + 1
                }
                for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, d) }
            }
            walk(root, 0)
        }
        if (truncated) sb.append("… truncated at $MAX_ELEMENTS elements\n")
        if (map.isEmpty()) sb.append("(no accessible elements — screen may be a game/canvas/WebView without a11y; use screenshot)\n")
        last = map
        return sb.toString()
    }

    /** Snapshot if needed and return the element, or null. */
    fun element(svc: AgentAccessibilityService, id: Int): Element? {
        if (last.isEmpty()) snapshot(svc)
        return last[id]
    }

    /** Case-insensitive search over text, content description, hint and view id. */
    fun find(svc: AgentAccessibilityService, query: String): List<Element> {
        snapshot(svc)
        val q = query.lowercase()
        return last.values.filter { e ->
            val n = e.node
            listOfNotNull(n.text, n.contentDescription, n.hintText, n.viewIdResourceName)
                .any { it.toString().lowercase().contains(q) }
        }
    }

    /** Hide the status bar / nav bar (small system windows) unless asked; keep the shade, dialogs, keyboard. */
    private fun keepWindow(svc: AgentAccessibilityService, w: AccessibilityWindowInfo): Boolean {
        if (w.type != AccessibilityWindowInfo.TYPE_SYSTEM) return true
        val r = Rect().also { w.getBoundsInScreen(it) }
        val screenH = svc.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return r.height() > screenH / 4
    }

    private fun describeWindow(w: AccessibilityWindowInfo): String {
        val type = when (w.type) {
            AccessibilityWindowInfo.TYPE_APPLICATION -> "app"
            AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "keyboard"
            AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
            AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "overlay"
            AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "divider"
            else -> "window"
        }
        val t = w.title?.toString()?.take(40)
        return if (t.isNullOrBlank()) type else "$type \"$t\""
    }

    private fun interesting(n: AccessibilityNodeInfo): Boolean =
        !n.text.isNullOrBlank() || !n.contentDescription.isNullOrBlank() ||
            n.isClickable || n.isLongClickable || n.isEditable || n.isScrollable || n.isCheckable ||
            (n.viewIdResourceName != null && n.childCount == 0)

    private fun line(id: Int, n: AccessibilityNodeInfo, r: Rect): String {
        val sb = StringBuilder("[").append(id).append("] ")
        sb.append(n.className?.toString()?.substringAfterLast('.') ?: "View")
        val text = if (n.isPassword) "•••" else if (n.isShowingHintText) null else n.text?.toString()
        if (!text.isNullOrBlank()) sb.append(" \"").append(clip(text)).append('"')
        n.contentDescription?.toString()?.takeIf { it.isNotBlank() && it != text }
            ?.let { sb.append(" desc=\"").append(clip(it)).append('"') }
        if (n.isEditable) (n.hintText ?: if (n.isShowingHintText) n.text else null)?.toString()?.takeIf { it.isNotBlank() && it != text }
            ?.let { sb.append(" hint=\"").append(clip(it)).append('"') }
        n.viewIdResourceName?.let { sb.append(" #").append(it.substringAfter(":id/")) }
        sb.append(" @(").append(r.centerX()).append(',').append(r.centerY()).append(')')
        sb.append(" ").append(r.width()).append('x').append(r.height())
        val f = mutableListOf<String>()
        if (n.isClickable) f += "click"
        if (n.isLongClickable) f += "longclick"
        if (n.isEditable) f += "edit"
        if (n.isScrollable) f += "scroll"
        if (n.isCheckable) f += if (n.isChecked) "checked" else "unchecked"
        if (n.isSelected) f += "selected"
        if (n.isFocused) f += "focused"
        if (!n.isEnabled) f += "disabled"
        if (f.isNotEmpty()) sb.append(" {").append(f.joinToString(",")).append('}')
        return sb.toString()
    }

    private fun clip(s: String) = s.replace("\n", "⏎").let { if (it.length > 80) it.take(77) + "…" else it }
}
