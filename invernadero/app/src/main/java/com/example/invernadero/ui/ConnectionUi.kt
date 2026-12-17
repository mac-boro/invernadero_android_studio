package com.example.invernadero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.invernadero.data.ConnectionInfo
import com.example.invernadero.data.DeviceStatus

fun DeviceStatus.color(): Color = when (this) {
    DeviceStatus.ONLINE -> Color(0xFF2E7D32)
    DeviceStatus.OFFLINE -> Color(0xFFC62828)
    DeviceStatus.WAITING, DeviceStatus.NOT_LINKED, DeviceStatus.RECONNECTING -> Color(0xFFEF6C00)
    DeviceStatus.CONNECTING, DeviceStatus.NO_INTERNET -> Color(0xFF757575)
}

fun agoText(sec: Long): String = when {
    sec < 5 -> "ahora mismo"
    sec < 60 -> "hace $sec s"
    sec < 3600 -> "hace ${sec / 60} min"
    sec < 86400 -> "hace ${sec / 3600} h"
    else -> "hace ${sec / 86400} d"
}

@Composable
fun StatusDot(status: DeviceStatus, modifier: Modifier = Modifier) {
    Box(modifier.size(12.dp).background(status.color(), CircleShape))
}

@Composable
fun ConnectionBanner(
    info: ConnectionInfo,
    modifier: Modifier = Modifier,
    onLink: (() -> Unit)? = null
) {
    val ago = info.secondsAgo?.let { agoText(it) } ?: ""
    val (title, detail) = when (info.status) {
        DeviceStatus.CONNECTING ->
            "Conectando con la nube…" to null
        DeviceStatus.RECONNECTING -> {
            val sec = info.retryInSeconds ?: 0L
            val reason = info.retryReason?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
            "Reconectando con Firebase (intento ${info.retryAttempt})…" to
                "Reintentando en $sec s$reason"
        }
        DeviceStatus.NO_INTERNET ->
            "Sin internet en este teléfono" to "Reconecta para ver y controlar tu invernadero."
        DeviceStatus.NOT_LINKED ->
            "Sin ESP32 vinculado" to "Vincula tu dispositivo para empezar."
        DeviceStatus.WAITING ->
            "Esperando al ESP32…" to "Aún no ha enviado datos. Revisa que esté encendido y con WiFi."
        DeviceStatus.ONLINE ->
            "ESP32 en línea" to "Último dato $ago"
        DeviceStatus.OFFLINE ->
            "ESP32 desconectado" to
                "Última conexión $ago. Sigue regulando solo con los últimos umbrales guardados."
    }
    val busy = info.status in setOf(
        DeviceStatus.CONNECTING,
        DeviceStatus.WAITING,
        DeviceStatus.RECONNECTING,
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = info.status.color().copy(alpha = 0.15f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = info.status.color()
                )
            } else {
                StatusDot(info.status)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            if (info.status == DeviceStatus.NOT_LINKED && onLink != null) {
                TextButton(onClick = onLink) { Text("Vincular") }
            }
        }
    }
}