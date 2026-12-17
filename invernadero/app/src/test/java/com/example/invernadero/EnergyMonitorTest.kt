package com.example.invernadero

import com.example.invernadero.data.EnergyMonitor
import com.example.invernadero.data.PendingCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyMonitorTest {

    @Test
    fun `shouldUseEcoRefresh activates on power save mode or low battery`() {
        assertTrue(
            EnergyMonitor.shouldUseEcoRefresh(
                powerSaveMode = true,
                isCharging = true,
                batteryPct = 80,
            ),
        )
        assertTrue(
            EnergyMonitor.shouldUseEcoRefresh(
                powerSaveMode = false,
                isCharging = false,
                batteryPct = 20,
            ),
        )
        assertFalse(
            EnergyMonitor.shouldUseEcoRefresh(
                powerSaveMode = false,
                isCharging = true,
                batteryPct = 15,
            ),
        )
        assertFalse(
            EnergyMonitor.shouldUseEcoRefresh(
                powerSaveMode = false,
                isCharging = false,
                batteryPct = 55,
            ),
        )
    }

    @Test
    fun `pending command stores validated thresholds and checksum`() {
        val cmd = PendingCommand(
            uid = "user-1",
            tempThreshold = 28.0,
            humThreshold = 45.0,
            checksum = "abcd1234",
            createdAt = 999L,
        )
        assertEquals("user-1", cmd.uid)
        assertEquals(28.0, cmd.tempThreshold, 0.001)
        assertEquals(45.0, cmd.humThreshold, 0.001)
        assertEquals("abcd1234", cmd.checksum)
    }
}
