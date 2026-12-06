package dev.burakbey.jarvis.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiDumpTest {
    // Trimmed from a real `uiautomator dump`: attributes not read by UiDump are left out.
    private val xml = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node class="android.widget.FrameLayout" package="com.example" text="" content-desc="" resource-id="" enabled="true" bounds="[0,0][1080,2340]">
    <node class="android.widget.TextView" package="com.example" text="Inbox &amp; more" content-desc="" enabled="true" bounds="[0,100][1080,200]" />
    <node class="android.widget.LinearLayout" package="com.example" text="" content-desc="" clickable="true" enabled="true" bounds="[0,200][1080,400]">
      <node class="android.widget.Button" package="com.example" text="Send" content-desc="Send message" resource-id="com.example:id/send" clickable="true" enabled="true" bounds="[900,250][1060,350]" />
    </node>
    <node class="android.widget.EditText" package="com.example" text="" content-desc="" hint="Message" resource-id="com.example:id/input" focused="true" enabled="true" bounds="[0,2200][900,2340]" />
    <node class="android.widget.CheckBox" package="com.example" text="Line one&#10;line two" checkable="true" checked="true" enabled="true" bounds="[0,400][100,500]" />
    <node class="android.widget.Button" package="com.example" text="Offscreen" clickable="true" enabled="true" bounds="[0,3000][100,3100]" />
    <node class="android.widget.Button" package="com.example" text="Off" clickable="true" enabled="false" bounds="[10,10][20,20]" />
    <node class="android.view.View" package="com.example" text="" content-desc="" enabled="true" bounds="[0,0][10,10]" />
  </node>
</hierarchy>"""

    @Test
    fun listsElementsLikeScreenReader() {
        val screen = UiDump.parse(xml, 1080, 2340, "dev.burakbey.jarvis")
        assertEquals(
            """
            Screen size: 1080x2340. Foreground app: com.example
            [1] TextView "Inbox & more" @(540,150)
            [2] LinearLayout {click} @(540,300)
              [3] Button "Send" desc="Send message" id=send {click} @(980,300)
            [4] EditText hint="Message" id=input {edit,focused} @(450,2270)
            [5] CheckBox "Line one line two" {checked} @(50,450)
            [6] Button "Off" {click,disabled} @(15,15)
            """.trimIndent() + "\n",
            screen.text,
        )
        assertEquals("com.example", screen.foregroundPackage)
        assertEquals(
            UiDump.Element(3, 980, 300, "[3] Button \"Send\" desc=\"Send message\" id=send {click} @(980,300)", "Send", 900, 250, 1060, 350),
            screen.elements[2],
        )
        assertEquals("Send message", UiDump.parse(xml.replace("text=\"Send\"", "text=\"\""), 1080, 2340, "x").elements[2].label)
    }

    @Test
    fun capsElementCount() {
        val screen = UiDump.parse(xml, 1080, 2340, "dev.burakbey.jarvis", maxElements = 2)
        assertEquals(2, screen.elements.size)
        assertTrue(screen.text.endsWith("(more elements not shown; scroll to see more)\n"))
    }

    @Test
    fun withholdsPasswordWindowsAndJarvisItself() {
        val password = xml.replace("hint=\"Message\"", "hint=\"Message\" password=\"true\"")
        val hidden = UiDump.parse(password, 1080, 2340, "dev.burakbey.jarvis")
        assertEquals("This window is private.", hidden.text)
        assertTrue(hidden.elements.isEmpty())
        assertEquals("This window is private.", UiDump.parse(xml, 1080, 2340, "com.example").text)
    }
}
