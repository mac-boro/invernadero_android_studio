package com.example.invernadero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.invernadero.data.ConfigAckStatus
import com.example.invernadero.data.DeviceStatus
import com.example.invernadero.data.Limits

@Composable
fun AutomationScreen(vm: GreenhouseViewModel) {
    val (data, _, ackStatus) = vm.validated.collectAsState().value
    val (tempThreshold, humThreshold) = data.config
    val conn by vm.connection.collectAsState()
    val pendingSyncCount by vm.pendingSyncCount.collectAsState()

    var tempTh by remember(tempThreshold) {
        mutableFloatStateOf(tempThreshold.toFloat())
    }
    var humTh by remember(humThreshold) {
        mutableFloatStateOf(humThreshold.toFloat())
    }
    var saved by remember { mutableStateOf(value = false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ConnectionBanner(conn)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Extractor", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text("Umbral de temperatura: ${tempTh.toInt()} °C")
                Slider(
                    value = tempTh,
                    onValueChange = {
                        tempTh = it
                        saved = false
                    },
                    valueRange = Limits.MIN_TEMP_THRESHOLD.toFloat()..Limits.MAX_TEMP_THRESHOLD.toFloat(),
                )
                Text(
                    "En modo automático, el extractor se enciende cuando la temperatura supera este valor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Riego", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text("Umbral de humedad del suelo: ${humTh.toInt()} %")
                Slider(
                    value = humTh,
                    onValueChange = {
                        humTh = it
                        saved = false
                    },
                    valueRange = Limits.MIN_HUM_THRESHOLD.toFloat()..Limits.MAX_HUM_THRESHOLD.toFloat(),
                )
                Text(
                    "En modo automático, el riego se activa cuando la humedad del suelo baja de este valor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val phoneOffline =
            (conn.status == DeviceStatus.NO_INTERNET) || (conn.status == DeviceStatus.RECONNECTING)

        if (phoneOffline) {
            Text(
                "Sin conexión con Firebase: al guardar, los umbrales quedarán en la cola local " +
                    "y se sincronizarán automáticamente cuando vuelva internet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (conn.status == DeviceStatus.OFFLINE) {
            Text(
                "ESP32 desconectado: los umbrales se guardarán en la nube y el ESP32 los " +
                    "aplicará y confirmará (ACK) cuando vuelva a conectarse.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Button(
            onClick = {
                vm.saveThresholds(tempTh.toInt().toDouble(), humTh.toInt().toDouble())
                saved = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (phoneOffline) "Guardar en cola offline" else "Guardar umbrales")
        }

        ConfigAckCard(
            ackStatus = ackStatus,
            pendingSyncCount = pendingSyncCount,
            saved = saved,
        )
    }
}

@Composable
private fun ConfigAckCard(
    ackStatus: ConfigAckStatus,
    pendingSyncCount: Int,
    saved: Boolean,
) {
    if (pendingSyncCount > 0) {
        Card(Modifier.fillMaxWidth()) {
            Text(
                "Guardado localmente en cola Room ($pendingSyncCount pendiente). " +
                    "Se sincronizará automáticamente con Firebase al volver internet.",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        return
    }

    when (ackStatus) {
        ConfigAckStatus.CONFIRMED -> {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Confirmación (ACK) recibida del ESP32: umbrales verificados con CRC-32.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        ConfigAckStatus.PENDING -> {
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Umbrales enviados con CRC-32. Esperando confirmación (ACK) del ESP32…",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        ConfigAckStatus.NONE -> {
            if (saved) {
                Text(
                    "Umbrales guardados.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
