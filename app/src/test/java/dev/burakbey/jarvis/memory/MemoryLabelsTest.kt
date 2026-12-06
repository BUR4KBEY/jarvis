package dev.burakbey.jarvis.memory

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MemoryLabelsTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun englishIsUnchangedAndUnknownTextPassesThrough() {
        val task = MemoryStore.Item(MemoryStore.Kind.TASK, 1, "open maps", "Interrupted · 23/11/2026 08:00")
        assertEquals("Interrupted · 23/11/2026 08:00", MemoryLabels.detail(ctx, task))
        assertEquals("Opened Maps.", MemoryLabels.word(ctx, "Opened Maps."))
        val fact = MemoryStore.Item(MemoryStore.Kind.FACT, 3, "I prefer short answers", "How to answer")
        assertEquals("I prefer short answers", MemoryLabels.title(ctx, fact))
    }
}
