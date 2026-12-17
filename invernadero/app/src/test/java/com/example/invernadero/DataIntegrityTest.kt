package com.example.invernadero

import com.example.invernadero.data.Actuator
import com.example.invernadero.data.Config
import com.example.invernadero.data.ConfigAckStatus
import com.example.invernadero.data.DataIntegrity
import com.example.invernadero.data.GreenhouseData
import com.example.invernadero.data.IntegrityStatus
import com.example.invernadero.data.Reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataIntegrityTest {

    @Test
    fun `validate filters out-of-range readings and keeps valid ones`() {
        val raw = GreenhouseData(
            air = Reading(temp = 120.0, hum = 55.0),
            soil = Reading(temp = Double.NaN, hum = -5.0),
        )

        val (data, integrity, _, filteredFields) = DataIntegrity.validate(raw)

        assertEquals(IntegrityStatus.OUT_OF_RANGE, integrity)
        assertNull(data.air.temp)
        assertEquals(55.0, data.air.hum)
        assertNull(data.soil.temp)
        assertNull(data.soil.hum)
        assertEquals(3, filteredFields.size)
    }

    @Test
    fun `validate verifies matching telemetry checksum`() {
        val base = GreenhouseData(
            air = Reading(temp = 24.5, hum = 60.0),
            soil = Reading(hum = 42.0),
            fan = Actuator(state = true),
            irrigation = Actuator(state = false),
            lastSeen = 1700000000000L,
        )
        val raw = base.copy(checksum = DataIntegrity.telemetryChecksum(base))

        val (data, integrity) = DataIntegrity.validate(raw)

        assertEquals(IntegrityStatus.VERIFIED, integrity)
        assertEquals(24.5, data.air.temp)
        assertEquals(42.0, data.soil.hum)
        // Verifica el vector canónico exacto "24.5;60.0;;42.0;1;0" para coincidir con el ESP32
        assertEquals(DataIntegrity.crc32Hex("24.5;60.0;;42.0;1;0"), raw.checksum)
    }

    @Test
    fun `validate discards corrupted payload and keeps previous valid readings`() {
        val previousValid = GreenhouseData(
            air = Reading(temp = 23.0, hum = 58.0),
            soil = Reading(hum = 45.0),
        )
        val corrupted = GreenhouseData(
            air = Reading(temp = 39.0, hum = 99.0),
            soil = Reading(hum = 10.0),
            checksum = "deadbeef",
        )

        val result = DataIntegrity.validate(corrupted, previousValid)

        assertEquals(IntegrityStatus.CORRUPTED, result.integrity)
        assertEquals(23.0, result.data.air.temp)
        assertEquals(45.0, result.data.soil.hum)
    }

    @Test
    fun `resolveConfigAck tracks pending and confirmed states`() {
        val sum = DataIntegrity.configChecksum(28.0, 35.0)
        assertEquals(ConfigAckStatus.NONE, DataIntegrity.resolveConfigAck(Config()))
        assertEquals(
            ConfigAckStatus.PENDING,
            DataIntegrity.resolveConfigAck(Config(28.0, 35.0, checksum = sum)),
        )
        assertEquals(
            ConfigAckStatus.CONFIRMED,
            DataIntegrity.resolveConfigAck(
                Config(28.0, 35.0, checksum = sum, ackChecksum = sum.uppercase()),
            ),
        )
    }

    @Test
    fun `backoffSeconds progresses exponentially up to max 60 seconds`() {
        val expected = listOf(2L, 4L, 8L, 16L, 32L, 60L, 60L)
        val actual = (1..7).map { DataIntegrity.backoffSeconds(it) }
        assertEquals(expected, actual)
        assertTrue(DataIntegrity.clampTempThreshold(99.0) == 50.0)
        assertTrue(DataIntegrity.clampHumThreshold(-10.0) == 0.0)
    }
}
