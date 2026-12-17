package com.example.invernadero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.invernadero.data.Actuator
import com.example.invernadero.data.DeviceEnergy
import com.example.invernadero.data.DeviceStatus
import com.example.invernadero.data.IntegrityStatus
import com.example.invernadero.data.Limits
import com.example.invernadero.data.PhoneEnergyInfo
import com.example.invernadero.data.Reading
import com.example.invernadero.data.ReadingRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun fmt(v: Double): String = "%.1f".format(Locale.US, v)

@Composable
fun PanelScreen(vm: GreenhouseViewModel, onGoToDevice: () -> Unit) {
    val (d, integrity, _, filteredFields) = vm.validated.collectAsState().value
    val conn by vm.connection.collectAsState()
    val bufferedCount by vm.bufferedCount.collectAsState()
    val pendingSyncCount by vm.pendingSyncCount.collectAsState()
    val recentBuffered by vm.recentBuffered.collectAsState()
    val phoneEnergy by vm.phoneEnergy.collectAsState()
    val online = conn.status == DeviceStatus.ONLINE
    val suffix = if (online) "" else " (último dato conocido)"

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ConnectionBanner(conn, onLink = onGoToDevice)
        IntegrityBanner(integrity, filteredFields)

        // ----- Alertas (HU-11 y HU-12) -----
        d.air.temp?.takeIf { it > Limits.CRITICAL_AIR_TEMP }?.let {
            AlertCard("Temperatura crítica en la atmósfera: ${fmt(it)} °C. Revisa el extractor.$suffix")
        }
        d.soil.hum?.takeIf { it < Limits.CRITICAL_SOIL_HUM }?.let {
            AlertCard("Humedad del suelo crítica: ${fmt(it)} %. Revisa el riego.$suffix")
        }

        // ----- Sensores -----
        SensorCard("Atmósfera", d.air, dimmed = !online)
        SensorCard("Suelo", d.soil, dimmed = !online)

        // ----- Actuadores -----
        ActuatorCard(
            name = "Extractor",
            a = d.fan,
            enabled = online,
            onToggle = { vm.setManual("fan", it) },
            onAuto = { vm.setAuto("fan") },
        )
        ActuatorCard(
            name = "Riego",
            a = d.irrigation,
            enabled = online,
            onToggle = { vm.setManual("irrigation", it) },
            onAuto = { vm.setAuto("irrigation") },
        )

        if (!online) {
            Text(
                "Los controles manuales se activan cuando el ESP32 está en línea.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LocalBufferCard(
            bufferedCount = bufferedCount,
            pendingSyncCount = pendingSyncCount,
            recent = recentBuffered,
        )
        EnergyMonitorCard(phoneEnergy = phoneEnergy, deviceEnergy = d.energy)
    }
}

@Composable
private fun SensorCard(title: String, r: Reading, dimmed: Boolean) {
    Card(Modifier.fillMaxWidth().alpha(if (dimmed) 0.6f else 1f)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            // La temperatura es opcional: solo aparece si el sensor existe y publica datos
            r.temp?.let { Text("Temperatura: ${fmt(it)} °C") }
            Text("Humedad: ${r.hum?.let { fmt(it) } ?: "--"} %")
        }
    }
}

@Composable
private fun IntegrityBanner(status: IntegrityStatus, filteredFields: List<String>) {
    when (status) {
        IntegrityStatus.VERIFIED -> {
            Text(
                "Integridad de lectura verificada (CRC-32).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        IntegrityStatus.OUT_OF_RANGE -> {
            val detail = filteredFields.joinToString(", ")
            AlertCard("Lectura fuera de rango descartada: $detail.")
        }
        IntegrityStatus.CORRUPTED -> {
            AlertCard("Error de checksum CRC-32: la última trama recibida fue descartada.")
        }
        IntegrityStatus.UNVERIFIED -> {
            Text(
                "Filtro de rango activo (sin checksum del ESP32).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AlertCard(msg: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("⚠ $msg", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

@Composable
private fun ActuatorCard(
    name: String,
    a: Actuator,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onAuto: () -> Unit
) {
    // Hay una orden manual enviada que el ESP32 todavía no ha confirmado
    val pending = enabled && a.manual && a.cmd != a.state

    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (a.state) "ENCENDIDO" else "APAGADO",
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (a.manual) "Modo manual" else "Modo automático",
                    style = MaterialTheme.typography.bodySmall
                )
                if (pending) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Enviando orden…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                // El switch refleja el estado REAL confirmado por el ESP32 (HU-06 / HU-07)
                Switch(checked = a.state, onCheckedChange = onToggle, enabled = enabled)
                if (a.manual) {
                    TextButton(onClick = onAuto, enabled = enabled) { Text("Volver a auto") }
                }
            }
        }
    }
}

@Composable
private fun LocalBufferCard(
    bufferedCount: Int,
    pendingSyncCount: Int,
    recent: List<ReadingRecord>,
) {
    var expanded by remember { mutableStateOf(value = false) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Búfer local (Room/SQLite)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "$bufferedCount / ${Limits.LOCAL_BUFFER_CAPACITY} lecturas almacenadas en disco.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (pendingSyncCount > 0) {
                        Text(
                            "$pendingSyncCount comando(s) pendiente(s) de sincronizar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (recent.isNotEmpty()) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Ocultar" else "Ver recientes")
                    }
                }
            }
            if (expanded && recent.isNotEmpty()) {
                recent.forEach { ( _, _, airTemp, airHum, _, soilHum, _, _, _, _, _, _, savedAt) ->
                    val time = timeFormatter.format(Date(savedAt))
                    val airT = airTemp?.let { "${fmt(it)} °C" } ?: "--"
                    val airH = airHum?.let { "${fmt(it)} %" } ?: "--"
                    val soilH = soilHum?.let { "${fmt(it)} %" } ?: "--"
                    Text(
                        "$time · Aire: $airT / $airH · Suelo: $soilH",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EnergyMonitorCard(phoneEnergy: PhoneEnergyInfo, deviceEnergy: DeviceEnergy) {
    var expanded by remember { mutableStateOf(value = false) }
    val modeLabel = if (phoneEnergy.ecoPollingActive) {
        "Eco (${phoneEnergy.refreshIntervalSec} s)"
    } else {
        "Normal (${phoneEnergy.refreshIntervalSec} s)"
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Consumo y energía (software)", style = MaterialTheme.typography.titleMedium)
                    val pctText = phoneEnergy.batteryPct?.let { "$it%" } ?: "--"
                    val powerText = phoneEnergy.powerMw?.let { " · ${fmt(it)} mW" } ?: ""
                    Text(
                        "Móvil: $pctText$powerText · Refresco: $modeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Ocultar" else "Detalles")
                }
            }
            if (expanded) {
                val maText = phoneEnergy.currentMa?.let { "${fmt(it)} mA" } ?: "N/D en este equipo"
                val batTempText = phoneEnergy.batteryTempC?.let { "${fmt(it)} °C" } ?: "--"
                Text(
                    "PMIC móvil: corriente $maText · temp. batería $batTempText · " +
                        if (phoneEnergy.powerSaveMode) "Ahorro SO activo" else "Ahorro SO inactivo",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val sleepText = if (deviceEnergy.modemSleep) "activo" else "inactivo"
                val estMaText = deviceEnergy.estAvgMa?.let { "~${fmt(it)} mA" } ?: "--"
                val fanDuty = deviceEnergy.fanDutyPct?.let { "${fmt(it)}%" } ?: "--"
                val pumpDuty = deviceEnergy.pumpDutyPct?.let { "${fmt(it)}%" } ?: "--"
                Text(
                    "ESP32 (estimación software): Modem-Sleep $sleepText · " +
                        "Extractor $fanDuty · Riego $pumpDuty · Promedio $estMaText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}