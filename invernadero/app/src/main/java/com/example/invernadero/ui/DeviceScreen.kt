package com.example.invernadero.ui

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.invernadero.data.PairingUi

@Composable
fun DeviceScreen(vm: GreenhouseViewModel) {
    val linked by vm.linked.collectAsState()
    val conn by vm.connection.collectAsState()
    val pairing by vm.pairing.collectAsState()
    val context = LocalContext.current

    var confirmUnlink by remember { mutableStateOf(value = false) }
    var copied by remember { mutableStateOf(value = false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ConnectionBanner(conn)

        when (linked) {
            null -> {
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Consultando estado del dispositivo…")
                    }
                }
            }

            false -> {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Vincular nuevo ESP32", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Genera un código de vinculación único para conectar tu ESP32 a esta cuenta.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Button(
                    onClick = {
                        copied = false
                        vm.pair()
                    },
                    enabled = pairing !is PairingUi.Working,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Vincular ESP32")
                }
            }

            true -> {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("ESP32 vinculado", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Tu cuenta ya tiene un ESP32 asociado. Puedes desvincularlo si necesitas configurar otro dispositivo.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { confirmUnlink = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Desvincular ESP32")
                }
            }
        }

        when (val state = pairing) {
            PairingUi.Idle -> Unit

            PairingUi.Working -> {
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Creando credenciales del dispositivo…")
                    }
                }
            }

            is PairingUi.Ready -> {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Código de vinculación",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Copia este código y pégalo en el ESP32. Por seguridad, no volverá a mostrarse.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.height(8.dp))
                        SelectionContainer {
                            Text(
                                state.code,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val clipboard =
                                        context.getSystemService(ClipboardManager::class.java)
                                    @Suppress("UsePropertyAccessSyntax")
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText("Código de vinculación", state.code),
                                    )
                                    copied = true
                                },
                            ) {
                                Text("Copiar código")
                            }
                            TextButton(onClick = { vm.dismissCode() }) {
                                Text("Cerrar")
                            }
                        }
                        if (copied) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Código copiado al portapapeles.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            is PairingUi.Error -> {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            state.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { vm.dismissCode() }) {
                            Text("Cerrar")
                        }
                    }
                }
            }
        }
    }

    if (confirmUnlink) {
        AlertDialog(
            onDismissRequest = { confirmUnlink = false },
            title = { Text("¿Desvincular ESP32?") },
            text = {
                Text("El dispositivo dejará de estar asociado a tu cuenta y deberás generar un nuevo código si quieres volver a conectarlo.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUnlink = false
                        vm.unlink()
                    },
                ) {
                    Text("Desvincular")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnlink = false }) {
                    Text("Cancelar")
                }
            },
        )
    }
}
