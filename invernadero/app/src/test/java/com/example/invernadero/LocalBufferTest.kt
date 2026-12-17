package com.example.invernadero

import com.example.invernadero.data.Actuator
import com.example.invernadero.data.Config
import com.example.invernadero.data.GreenhouseData
import com.example.invernadero.data.IntegrityStatus
import com.example.invernadero.data.Reading
import com.example.invernadero.data.ReadingRecord
import com.example.invernadero.data.ValidatedGreenhouseState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBufferTest {

    @Test
    fun `fromValidated and toGreenhouseData roundtrip preserves readings`() {
        val state = ValidatedGreenhouseState(
            data = GreenhouseData(
                air = Reading(temp = 25.4, hum = 61.2),
                soil = Reading(temp = null, hum = 38.0),
                fan = Actuator(state = true),
                irrigation = Actuator(state = false),
                config = Config(tempThreshold = 29.0, humThreshold = 35.0),
                lastSeen = 1700000005000L,
            ),
            integrity = IntegrityStatus.VERIFIED,
        )

        val record = ReadingRecord.fromValidated(uid = "user-1", state = state, savedAt = 1234L)
        val restored = record.toGreenhouseData()

        assertEquals(25.4, restored.air.temp)
        assertEquals(61.2, restored.air.hum)
        assertEquals(38.0, restored.soil.hum)
        assertTrue(restored.fan.state)
        assertFalse(restored.irrigation.state)
        assertEquals(29.0, restored.config.tempThreshold, 0.001)
        assertEquals(1700000005000L, restored.lastSeen)
    }

    @Test
    fun `hasSameReading detects identical vs changed readings`() {
        val base = ReadingRecord.fromValidated(
            uid = "user-1",
            state = ValidatedGreenhouseState(
                data = GreenhouseData(
                    air = Reading(temp = 24.0, hum = 50.0),
                    soil = Reading(hum = 40.0),
                    lastSeen = 1000L,
                ),
            ),
            savedAt = 10L,
        )
        val duplicate = base.copy(id = 2, savedAt = 20L)
        val updated = base.copy(airTemp = 24.5, savedAt = 30L)

        assertTrue(base.hasSameReading(duplicate))
        assertFalse(base.hasSameReading(updated))
    }
}
