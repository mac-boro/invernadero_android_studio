package com.example.invernadero.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.invernadero.data.Reading

@Composable
fun HomeScreen(uid: String, onLogout: () -> Unit) {
    val vm: GreenhouseViewModel = viewModel(factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>) = GreenhouseViewModel(uid) as T
    })
    val d by vm.data.collectAsState()

    var tempTh by remember(d.config.tempThreshold) { mutableFloatStateOf(d.config.tempThreshold.toFloat()) }
    var humTh by remember(d.config.humThreshold) { mutableFloatStateOf(d.config.humThreshold.toFloat()) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Invernadero", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = onLogout) { Text("Salir") }
        }

        SensorCard("Atmósfera", d.air)
        SensorCard("Suelo", d.soil)

        // Alertas (valores críticos de ejemplo; mejor definirlos en el firmware)
        if (d.air.temp > 40) AlertCard("Temperatura crítica: ${d.air.temp} °C")
        if (d.soil.hum < 15) AlertCard("Humedad del suelo crítica: ${d.soil.hum} %")

        ActuatorRow("Extractor", d.fan.state, d.fan.manual,
            onToggle = { vm.setManual("fan", it) }, onAuto = { vm.setAuto("fan") })
        ActuatorRow("Riego", d.irrigation.state, d.irrigation.manual,
            onToggle = { vm.setManual("irrigation", it) }, onAuto = { vm.setAuto("irrigation") })

        Text("Umbral temperatura extractor: ${tempTh.toInt()} °C")
        Slider(value = tempTh, onValueChange = { tempTh = it }, valueRange = 10f..50f)
        Text("Umbral humedad riego: ${humTh.toInt()} %")
        Slider(value = humTh, onValueChange = { humTh = it }, valueRange = 0f..100f)
        Button(onClick = { vm.saveThresholds(tempTh.toDouble(), humTh.toDouble()) }) {
            Text("Guardar umbrales")
        }
    }
}

@Composable
private fun SensorCard(title: String, r: Reading) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text("Temperatura: ${r.temp} °C")
            Text("Humedad: ${r.hum} %")
        }
    }
}

@Composable
private fun AlertCard(msg: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    ) { Text("⚠ $msg", Modifier.padding(16.dp)) }
}

@Composable
private fun ActuatorRow(
    name: String, on: Boolean, manual: Boolean,
    onToggle: (Boolean) -> Unit, onAuto: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text("$name: ${if (on) "ENCENDIDO" else "APAGADO"}")
            Text(if (manual) "Modo manual" else "Modo automático",
                style = MaterialTheme.typography.bodySmall)
        }
        Row {
            if (manual) TextButton(onClick = onAuto) { Text("Auto") }
            Switch(checked = on, onCheckedChange = onToggle)
        }
    }
}
