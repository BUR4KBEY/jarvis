package dev.burakbey.jarvis.shizuku

import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element as XmlNode

/**
 * Turns a `uiautomator dump` into the same numbered element list that
 * [dev.burakbey.jarvis.accessibility.ScreenReader] builds from the accessibility tree.
 */
object UiDump {
    const val MAX_ELEMENTS = 300
    private const val MAX_TEXT = 100
    private val BOUNDS = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

    /**
     * A listed element: [line] is its entry in the text, ([x], [y]) its center for tapping, [label] its text or
     * description, and [left]..[bottom] its bounds in screen pixels.
     */
    data class Element(
        val id: Int,
        val x: Int,
        val y: Int,
        val line: String,
        val label: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    class Screen(val text: String, val elements: List<Element>, val foregroundPackage: String?)

    /** [ownPackage] is withheld like ScreenReader withholds Jarvis' own window. Throws on malformed XML. */
    fun parse(
        xml: String,
        screenWidth: Int,
        screenHeight: Int,
        ownPackage: String,
        maxElements: Int = MAX_ELEMENTS,
    ): Screen {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement.nodes().firstOrNull()
            ?: return Screen("No active application window.", emptyList(), null)
        val foreground = root.getAttribute("package").ifEmpty { null }
        // A parent may repeat a password field's text, so the whole window is withheld.
        if (foreground == null || foreground == ownPackage || root.anyPassword()) {
            return Screen("This window is private.", emptyList(), null)
        }
        val out = StringBuilder("Screen size: ${screenWidth}x$screenHeight. Foreground app: $foreground\n")
        val elements = ArrayList<Element>()
        walk(root, 0, elements, out, screenWidth, screenHeight, maxElements)
        if (elements.size >= maxElements) out.append("(more elements not shown; scroll to see more)\n")
        return Screen(out.toString(), elements, foreground)
    }

    private fun walk(
        node: XmlNode,
        depth: Int,
        elements: MutableList<Element>,
        out: StringBuilder,
        width: Int,
        height: Int,
        maxElements: Int,
    ) {
        if (depth >= 60 || elements.size >= maxElements || node.getAttribute("visible-to-user") == "false") return
        val (left, top, right, bottom) = BOUNDS.matchEntire(node.getAttribute("bounds"))
            ?.destructured?.toList()?.map(String::toInt) ?: return
        if (left >= width || right <= 0 || top >= height || bottom <= 0) return

        val className = node.getAttribute("class").substringAfterLast('.').ifEmpty { "View" }
        val text = node.getAttribute("text").clean()
        val desc = node.getAttribute("content-desc").clean()
        val hint = node.getAttribute("hint").clean()
        // uiautomator has no "editable" attribute.
        val editable = className.endsWith("EditText")
        val interesting = node.flag("clickable") || node.flag("long-clickable") || editable ||
            node.flag("scrollable") || node.flag("checkable") || text.isNotBlank() || desc.isNotBlank()

        var childDepth = depth
        if (interesting) {
            val id = elements.size + 1
            val flags = buildList {
                if (node.flag("clickable")) add("click")
                if (node.flag("long-clickable")) add("longclick")
                if (editable) add("edit")
                if (node.flag("scrollable")) add("scroll")
                if (node.flag("checkable")) add(if (node.flag("checked")) "checked" else "unchecked")
                if (node.flag("selected")) add("selected")
                if (node.flag("focused")) add("focused")
                if (node.getAttribute("enabled") == "false") add("disabled")
            }
            val x = (left + right) shr 1
            val y = (top + bottom) shr 1
            val line = buildString {
                append("[$id] ").append(className)
                if (text.isNotBlank()) append(" \"").append(text).append('"')
                if (desc.isNotBlank() && desc != text) append(" desc=\"").append(desc).append('"')
                if (hint.isNotBlank() && hint != text) append(" hint=\"").append(hint).append('"')
                node.getAttribute("resource-id").ifEmpty { null }?.let { append(" id=").append(it.substringAfter(":id/")) }
                if (flags.isNotEmpty()) append(" {").append(flags.joinToString(",")).append('}')
                append(" @(").append(x).append(',').append(y).append(')')
            }
            elements += Element(id, x, y, line, text.ifBlank { desc }, left, top, right, bottom)
            out.append("  ".repeat(depth.coerceAtMost(8))).append(line).append('\n')
            childDepth = depth + 1
        }
        for (child in node.nodes()) walk(child, childDepth, elements, out, width, height, maxElements)
    }

    private fun XmlNode.nodes(): List<XmlNode> {
        val children = childNodes
        return (0 until children.length).mapNotNull { (children.item(it) as? XmlNode)?.takeIf { n -> n.tagName == "node" } }
    }

    private fun XmlNode.anyPassword(): Boolean = flag("password") || nodes().any { it.anyPassword() }

    private fun XmlNode.flag(name: String) = getAttribute(name) == "true"

    private fun String.clean() = replace('\n', ' ').trim().let { if (it.length > MAX_TEXT) it.take(MAX_TEXT) + "…" else it }
}
