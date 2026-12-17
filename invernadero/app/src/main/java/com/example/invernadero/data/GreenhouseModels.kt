package com.example.invernadero.data

import com.google.firebase.database.IgnoreExtraProperties

// Firebase necesita constructor sin argumentos: todos los campos tienen valor por defecto.
// temp y hum son opcionales: si el ESP32 no publica un valor (p. ej. temperatura de suelo
// sin sensor), la app simplemente no lo muestra.
data class Reading(val temp: Double? = null, val hum: Double? = null)

// state = estado REAL del actuador (lo escribe el ESP32)
// manual = modo manual activo       (lo escribe la app)
// cmd    = orden manual deseada     (lo escribe la app)
data class Actuator(
    val state: Boolean = false,
    val manual: Boolean = false,
    val cmd: Boolean = false,
)

@IgnoreExtraProperties
data class Config(
    val tempThreshold: Double = 30.0,
    val humThreshold: Double = 40.0,
    val checksum: String? = null,
    val updatedAt: Long? = null,
    val ackChecksum: String? = null,
    val ackAt: Long? = null,
)

@IgnoreExtraProperties
data class DeviceEnergy(
    val modemSleep: Boolean = false,
    val syncPeriodMs: Long = 5000L,
    val fanDutyPct: Double? = null,
    val pumpDutyPct: Double? = null,
    val estAvgMa: Double? = null,
)

@IgnoreExtraProperties
data class GreenhouseData(
    val soil: Reading = Reading(),
    val air: Reading = Reading(),
    val fan: Actuator = Actuator(),
    val irrigation: Actuator = Actuator(),
    val config: Config = Config(),
    val energy: DeviceEnergy = DeviceEnergy(),
    val lastSeen: Long? = null,          // marca de tiempo del servidor (ms), la escribe el ESP32
    val checksum: String? = null,        // CRC-32 opcional enviado por el ESP32
)

enum class IntegrityStatus {
    VERIFIED,      // checksum presente y válido, y lecturas dentro de rango
    OUT_OF_RANGE,  // se filtraron lecturas fuera de rango físico válido
    CORRUPTED,     // checksum presente pero inválido (trama descartada)
    UNVERIFIED,    // el ESP32 aún no envía checksum (solo validación de rango)
}

enum class ConfigAckStatus {
    NONE,       // sin envío reciente pendiente de ACK
    PENDING,    // umbrales enviados; esperando confirmación del ESP32
    CONFIRMED,  // el ESP32 confirmó recepción con ackChecksum == checksum
}

data class ValidatedGreenhouseState(
    val data: GreenhouseData = GreenhouseData(),
    val integrity: IntegrityStatus = IntegrityStatus.UNVERIFIED,
    val ackStatus: ConfigAckStatus = ConfigAckStatus.NONE,
    val filteredFields: List<String> = emptyList(),
)

enum class DeviceStatus {
    CONNECTING,    // resolviendo estado con la nube
    RECONNECTING,  // listener falló o se canceló; reintentando con backoff exponencial
    NO_INTERNET,   // el teléfono no tiene conexión con Firebase
    NOT_LINKED,    // el usuario aún no vinculó un ESP32
    WAITING,       // vinculado, pero el ESP32 nunca ha enviado datos
    ONLINE,        // el ESP32 envió datos hace pocos segundos
    OFFLINE,       // el ESP32 dejó de reportar
}

sealed interface RetryState {
    data object Connected : RetryState
    data class Retrying(
        val attempt: Int,
        val secondsRemaining: Long,
        val reason: String? = null,
    ) : RetryState
}

data class ConnectionInfo(
    val status: DeviceStatus = DeviceStatus.CONNECTING,
    val secondsAgo: Long? = null,
    val retryAttempt: Int = 0,
    val retryInSeconds: Long? = null,
    val retryReason: String? = null,
)

sealed interface PairingUi {
    object Idle : PairingUi
    object Working : PairingUi
    data class Ready(val code: String) : PairingUi
    data class Error(val message: String) : PairingUi
}

object Limits {
    // Valores críticos de ejemplo para las alertas (HU-11 y HU-12)
    const val CRITICAL_AIR_TEMP = 40.0
    const val CRITICAL_SOIL_HUM = 15.0

    // Rangos físicos válidos para sensores (ej. DHT22 / SHT / sensor capacitivo de suelo)
    const val MIN_TEMP = -40.0
    const val MAX_TEMP = 85.0
    const val MIN_HUM = 0.0
    const val MAX_HUM = 100.0

    // Rangos válidos de configuración para umbrales
    const val MIN_TEMP_THRESHOLD = 10.0
    const val MAX_TEMP_THRESHOLD = 50.0
    const val MIN_HUM_THRESHOLD = 0.0
    const val MAX_HUM_THRESHOLD = 100.0

    // Segundos sin datos a partir de los cuales el ESP32 se considera desconectado
    // (el ESP32 reporta cada ~3 s)
    const val ONLINE_WINDOW_SEC = 20L

    // Parámetros de reintento con backoff exponencial (en segundos)
    const val INITIAL_RETRY_SEC = 2L
    const val MAX_RETRY_SEC = 60L

    // Capacidad máxima del búfer circular local en Room/SQLite por usuario
    const val LOCAL_BUFFER_CAPACITY = 100

    // Intervalos de refresco adaptativo (optimización de batería en móvil)
    const val NORMAL_REFRESH_SEC = 3L
    const val ECO_REFRESH_SEC = 10L
    const val LOW_BATTERY_PCT = 20
}
