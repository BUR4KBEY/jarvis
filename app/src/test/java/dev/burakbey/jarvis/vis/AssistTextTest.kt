package dev.burakbey.jarvis.vis

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistTextTest {
    private data class Node(
        override val className: String? = "android.widget.FrameLayout",
        override val text: String? = null,
        override val desc: String? = null,
        override val hint: String? = null,
        override val idEntry: String? = null,
        override val left: Int = 0,
        override val top: Int = 0,
        override val right: Int = 1080,
        override val bottom: Int = 2400,
        override val visible: Boolean = true,
        override val clickable: Boolean = false,
        override val longClickable: Boolean = false,
        override val editable: Boolean = false,
        override val checkable: Boolean = false,
        override val checked: Boolean = false,
        override val selected: Boolean = false,
        override val focused: Boolean = false,
        override val enabled: Boolean = true,
        override val sensitive: Boolean = false,
        val kids: List<Node> = emptyList(),
    ) : AssistNode {
        override val childCount get() = kids.size
        override fun child(index: Int): AssistNode = kids[index]
    }

    private fun render(vararg kids: Node, pkg: String? = "com.example", max: Int = 300) =
        AssistText.render(listOf(Node(kids = kids.toList())), pkg, 1080, 2400, max)

    @Test fun listsElementsInTheScreenReaderFormat() {
        val text = render(
            Node("android.widget.TextView", text = "Hello\nworld", desc = "Hello world", right = 100, bottom = 50),
            Node("android.widget.Button", text = "OK", idEntry = "ok", clickable = true, left = 100, top = 100, right = 300, bottom = 200),
            Node("android.widget.EditText", hint = "Search", editable = true, focused = true, top = 300, bottom = 400),
            Node("android.widget.CheckBox", text = "Wi-Fi", checkable = true, enabled = false, top = 400, bottom = 500),
            Node("android.widget.LinearLayout", clickable = true, top = 500, bottom = 600, kids = listOf(
                Node("android.widget.TextView", text = "Inner", top = 500, bottom = 600),
            )),
            Node("android.widget.Button", text = "Off screen", clickable = true, left = 2000, right = 2100),
            Node("android.widget.Button", text = "Hidden", clickable = true, visible = false),
        )
        assertEquals(
            """
            Screen size: 1080x2400. Foreground app: com.example
            [1] TextView "Hello world" @(50,25)
            [2] Button "OK" id=ok {click} @(200,150)
            [3] EditText hint="Search" {edit,focused} @(540,350)
            [4] CheckBox "Wi-Fi" {unchecked,disabled} @(540,450)
            [5] LinearLayout {click} @(540,550)
              [6] TextView "Inner" @(540,550)

            """.trimIndent(),
            text,
        )
    }

    @Test fun withholdsScreensWithSecretsOrNoKnownApp() {
        val secret = Node("android.widget.EditText", editable = true, sensitive = true)
        assertEquals("This window is private.", render(Node(text = "a", kids = listOf(secret))))
        assertEquals("This window is private.", render(Node(text = "a"), pkg = null))
        assertEquals("No active application window.", AssistText.render(emptyList(), "com.example", 1080, 2400))
    }

    @Test fun capsTheListAndSaysSo() {
        val text = render(*Array(5) { Node(text = "item $it") }, max = 3)
        assertTrue(text.contains("[3] FrameLayout \"item 2\""))
        assertFalse(text.contains("item 3"))
        assertTrue(text.endsWith("(more elements not shown; scroll to see more)\n"))
    }

    @Test fun recognisesPasswordInputTypes() {
        assertTrue(AssistText.isPasswordInput(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(AssistText.isPasswordInput(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(AssistText.isPasswordInput(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(AssistText.isPasswordInput(InputType.TYPE_NULL))
    }
}
