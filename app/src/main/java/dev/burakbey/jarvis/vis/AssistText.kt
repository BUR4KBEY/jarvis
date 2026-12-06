package dev.burakbey.jarvis.vis

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View

/** One view of the assist structure, with bounds already in screen coordinates. */
internal interface AssistNode {
    val className: String?
    val text: String?
    val desc: String?
    val hint: String?
    val idEntry: String?
    val left: Int
    val top: Int
    val right: Int
    val bottom: Int
    val visible: Boolean
    val clickable: Boolean
    val longClickable: Boolean
    val editable: Boolean
    val checkable: Boolean
    val checked: Boolean
    val selected: Boolean
    val focused: Boolean
    val enabled: Boolean
    val sensitive: Boolean
    val childCount: Int
    fun child(index: Int): AssistNode
}

/**
 * The app in front, as the numbered element list ScreenReader produces. The numbers name no accessibility node,
 * so they are for reading only; acting on the screen still needs a fresh ScreenReader snapshot.
 */
object AssistText {
    private const val MAX_ELEMENTS = 300
    private const val MAX_TEXT = 100
    private const val MAX_NODES = 1600

    fun from(structure: AssistStructure, maxElements: Int = MAX_ELEMENTS): String {
        var width = 0
        var height = 0
        val roots = (0 until structure.windowNodeCount).map { i ->
            val window = structure.getWindowNodeAt(i)
            width = maxOf(width, window.left + window.width)
            height = maxOf(height, window.top + window.height)
            val root = window.rootViewNode
            ViewNodeAdapter(root, window.left + root.left, window.top + root.top)
        }
        return render(roots, structure.activityComponent?.packageName, width, height, maxElements)
    }

    internal fun render(roots: List<AssistNode>, foreground: String?, width: Int, height: Int, maxElements: Int = MAX_ELEMENTS): String {
        if (roots.isEmpty()) return "No active application window."
        if (foreground == null || containsSensitiveContent(roots)) return "This window is private."

        val out = StringBuilder("Screen size: ${width}x$height. Foreground app: $foreground\n")
        var count = 0
        fun walk(node: AssistNode, depth: Int) {
            if (depth >= 60 || count >= maxElements || !node.visible || node.sensitive) return
            if (node.left >= width || node.right <= 0 || node.top >= height || node.bottom <= 0) return

            val text = node.text?.clean()
            val desc = node.desc?.clean()
            val hint = node.hint?.clean()
            val interesting = node.clickable || node.longClickable || node.editable || node.checkable ||
                !text.isNullOrBlank() || !desc.isNullOrBlank()

            var childDepth = depth
            if (interesting) {
                val id = ++count
                val flags = buildList {
                    if (node.clickable) add("click")
                    if (node.longClickable) add("longclick")
                    if (node.editable) add("edit")
                    if (node.checkable) add(if (node.checked) "checked" else "unchecked")
                    if (node.selected) add("selected")
                    if (node.focused) add("focused")
                    if (!node.enabled) add("disabled")
                }
                out.append("  ".repeat(depth.coerceAtMost(8)))
                out.append("[$id] ").append(node.className?.substringAfterLast('.') ?: "View")
                if (!text.isNullOrBlank()) out.append(" \"").append(text).append('"')
                if (!desc.isNullOrBlank() && desc != text) out.append(" desc=\"").append(desc).append('"')
                if (!hint.isNullOrBlank() && hint != text) out.append(" hint=\"").append(hint).append('"')
                node.idEntry?.let { out.append(" id=").append(it) }
                if (flags.isNotEmpty()) out.append(" {").append(flags.joinToString(",")).append('}')
                out.append(" @(").append((node.left + node.right) shr 1).append(',').append((node.top + node.bottom) shr 1).append(")\n")
                childDepth = depth + 1
            }
            for (i in 0 until node.childCount) walk(node.child(i), childDepth)
        }
        roots.forEach { walk(it, 0) }
        if (count >= maxElements) out.append("(more elements not shown; scroll to see more)\n")
        return out.toString()
    }

    private fun String.clean() = replace('\n', ' ').trim().let { if (it.length > MAX_TEXT) it.take(MAX_TEXT) + "…" else it }

    // A parent may repeat a child's text. Withhold the screen if inspection is incomplete.
    private fun containsSensitiveContent(roots: List<AssistNode>): Boolean {
        val pending = ArrayDeque(roots)
        var visited = 0
        while (pending.isNotEmpty()) {
            val node = pending.removeLast()
            if (++visited > MAX_NODES || node.sensitive || node.childCount > MAX_NODES - pending.size) return true
            for (i in 0 until node.childCount) pending.add(node.child(i))
        }
        return false
    }

    internal fun isPasswordInput(type: Int): Boolean {
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }
}

/** [left] and [top] are screen coordinates; a ViewNode's own are relative to its scrolled parent. */
private class ViewNodeAdapter(private val node: AssistStructure.ViewNode, override val left: Int, override val top: Int) : AssistNode {
    override val right get() = left + node.width
    override val bottom get() = top + node.height
    override val className: String? get() = node.className
    override val text get() = node.text?.toString()
    override val desc get() = node.contentDescription?.toString()
    override val hint: String? get() = node.hint
    override val idEntry: String? get() = node.idEntry
    override val visible get() = node.visibility == View.VISIBLE
    override val clickable get() = node.isClickable
    override val longClickable get() = node.isLongClickable
    override val editable get() = node.inputType != InputType.TYPE_NULL
    override val checkable get() = node.isCheckable
    override val checked get() = node.isChecked
    override val selected get() = node.isSelected
    override val focused get() = node.isFocused
    override val enabled get() = node.isEnabled
    override val sensitive
        get() = AssistText.isPasswordInput(node.inputType) ||
            node.autofillHints?.any { it.contains("password", ignoreCase = true) } == true ||
            node.htmlInfo?.attributes?.any { it.first == "type" && it.second == "password" } == true
    override val childCount get() = node.childCount
    override fun child(index: Int): AssistNode {
        val child = node.getChildAt(index)
        return ViewNodeAdapter(child, left - node.scrollX + child.left, top - node.scrollY + child.top)
    }
}
