package dev.burakbey.jarvis.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryDumpTest {
    @Test
    fun readsLevelAndCharging() {
        val dump = """
            Current Battery Service state:
              AC powered: false
              USB powered: true
              Wireless powered: false
              Max charging current: 500000
              status: 2
              health: 2
              present: true
              level: 85
              scale: 100
              voltage: 4123
        """.trimIndent()
        assertEquals(85 to true, FastActionExecutor.parseBattery(dump))
    }

    @Test
    fun scalesAndReadsDischarging() {
        assertEquals(50 to false, FastActionExecutor.parseBattery("  status: 3\n  level: 25\n  scale: 50\n"))
        assertEquals(40 to false, FastActionExecutor.parseBattery("  level: 40\n"))
    }

    @Test
    fun noLevelMeansNoAnswer() {
        assertNull(FastActionExecutor.parseBattery("Can't find service: battery"))
    }
}
