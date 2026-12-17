package com.example.invernadero.data

import java.util.Locale
import java.util.zip.CRC32

/**
 * Validación de rangos físicos, cálculo/verificación de checksum (CRC-32)
 * y cálculo de espera progresiva (backoff exponencial).
 */
object DataIntegrity {

    private fun fmtCanonical(value: Double): String = "%.1f".format(Locale.US, value)

    private fun fmtOptional(value: Double?): String = value?.let(::fmtCanonical) ?: ""

    fun crc32Hex(payload: String): String {
        val crc = CRC32()
        crc.update(payload.toByteArray(Charsets.UTF_8))
        return "%08x".format(Locale.US, crc.value)
    }

    /** Checksum canónico para la configuración de umbrales enviada al ESP32. */
    fun configChecksum(tempThreshold: Double, humThreshold: Double): String {
        val clampedTemp = clampTempThreshold(tempThreshold)
        val clampedHum = clampHumThreshold(humThreshold)
        return crc32Hex("${fmtCanonical(clampedTemp)};${fmtCanonical(clampedHum)}")
    }

    /** Checksum canónico de la telemetría publicada por el ESP32. */
    fun telemetryChecksum(data: GreenhouseData): String {
        val payload = listOf(
            fmtOptional(data.air.temp),
            fmtOptional(data.air.hum),
            fmtOptional(data.soil.temp),
            fmtOptional(data.soil.hum),
            if (data.fan.state) "1" else "0",
            if (data.irrigation.state) "1" else "0",
        ).joinToString(";")
        return crc32Hex(payload)
    }

    fun clampTempThreshold(value: Double): Double =
        if (value.isFinite()) {
            value.coerceIn(Limits.MIN_TEMP_THRESHOLD, Limits.MAX_TEMP_THRESHOLD)
        } else {
            Limits.MIN_TEMP_THRESHOLD
        }

    fun clampHumThreshold(value: Double): Double =
        if (value.isFinite()) {
            value.coerceIn(Limits.MIN_HUM_THRESHOLD, Limits.MAX_HUM_THRESHOLD)
        } else {
            Limits.MIN_HUM_THRESHOLD
        }

    fun isValidTemp(value: Double?): Boolean =
        (value != null) && value.isFinite() && (value in Limits.MIN_TEMP..Limits.MAX_TEMP)

    fun isValidHum(value: Double?): Boolean =
        (value != null) && value.isFinite() && (value in Limits.MIN_HUM..Limits.MAX_HUM)

    /**
     * Valida integridad (checksum si está presente) y filtra lecturas fuera de rango.
     * Si el checksum es inválido, descarta la nueva lectura conservando [previousValid].
     */
    fun validate(
        raw: GreenhouseData,
        previousValid: GreenhouseData = GreenhouseData(),
    ): ValidatedGreenhouseState {
        val ackStatus = resolveConfigAck(raw.config)

        val expectedChecksum = raw.checksum?.trim()?.lowercase()
        if (!expectedChecksum.isNullOrEmpty()) {
            val actual = telemetryChecksum(raw)
            if (actual != expectedChecksum) {
                return ValidatedGreenhouseState(
                    data = previousValid.copy(config = raw.config),
                    integrity = IntegrityStatus.CORRUPTED,
                    ackStatus = ackStatus,
                )
            }
        }

        val filtered = mutableListOf<String>()
        val cleanAir = sanitizeReading("atmósfera", raw.air, filtered)
        val cleanSoil = sanitizeReading("suelo", raw.soil, filtered)

        val cleanData = raw.copy(
            air = cleanAir,
            soil = cleanSoil,
        )

        val integrity = when {
            filtered.isNotEmpty() -> IntegrityStatus.OUT_OF_RANGE
            !expectedChecksum.isNullOrEmpty() -> IntegrityStatus.VERIFIED
            else -> IntegrityStatus.UNVERIFIED
        }

        return ValidatedGreenhouseState(
            data = cleanData,
            integrity = integrity,
            ackStatus = ackStatus,
            filteredFields = filtered,
        )
    }

    fun resolveConfigAck(config: Config): ConfigAckStatus {
        val sent = config.checksum?.trim()?.lowercase()
        if (sent.isNullOrEmpty()) return ConfigAckStatus.NONE
        val ack = config.ackChecksum?.trim()?.lowercase()
        return if (ack == sent) ConfigAckStatus.CONFIRMED else ConfigAckStatus.PENDING
    }

    /** Calcula la espera progresiva en segundos: 2, 4, 8, 16, 32, 60... */
    fun backoffSeconds(attempt: Int): Long {
        val safeAttempt = attempt.coerceAtLeast(1)
        val shift = (safeAttempt - 1).coerceAtMost(10)
        val raw = Limits.INITIAL_RETRY_SEC * (1L shl shift)
        return raw.coerceAtMost(Limits.MAX_RETRY_SEC)
    }

    private fun sanitizeReading(
        label: String,
        reading: Reading,
        filtered: MutableList<String>,
    ): Reading {
        val cleanTemp = when {
            reading.temp == null -> null
            isValidTemp(reading.temp) -> reading.temp
            else -> {
                filtered += "temperatura de $label (${reading.temp})"
                null
            }
        }
        val cleanHum = when {
            reading.hum == null -> null
            isValidHum(reading.hum) -> reading.hum
            else -> {
                filtered += "humedad de $label (${reading.hum})"
                null
            }
        }
        return Reading(temp = cleanTemp, hum = cleanHum)
    }
}
