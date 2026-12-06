package dev.burakbey.jarvis.vis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AssistScreenTest {
    @Test fun offerIsTakenOnceAndExpires() {
        AssistScreen.offer("screen", "com.example")
        assertEquals("screen" to "com.example", AssistScreen.take())
        assertNull(AssistScreen.take())

        AssistScreen.offer("old", null)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(31))
        assertNull(AssistScreen.take())
        assertNull(AssistScreen.take())
    }
}
