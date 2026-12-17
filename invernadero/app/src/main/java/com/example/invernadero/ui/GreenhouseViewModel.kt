package com.example.invernadero.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.invernadero.data.ConnectionInfo
import com.example.invernadero.data.DeviceStatus
import com.example.invernadero.data.EnergyMonitor
import com.example.invernadero.data.GreenhouseData
import com.example.invernadero.data.GreenhouseRepository
import com.example.invernadero.data.Limits
import com.example.invernadero.data.PairingUi
import com.example.invernadero.data.PhoneEnergyInfo
import com.example.invernadero.data.ReadingRecord
import com.example.invernadero.data.RetryState
import com.example.invernadero.data.ValidatedGreenhouseState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

class GreenhouseViewModel(uid: String, appContext: Context) : ViewModel() {

    private val repo = GreenhouseRepository(uid, appContext)
    private val energyMonitor = EnergyMonitor(appContext)
    private val whileSubscribed = SharingStarted.WhileSubscribed(5000)

    val validated: StateFlow<ValidatedGreenhouseState> =
        repo.validatedData.stateIn(viewModelScope, whileSubscribed, ValidatedGreenhouseState())

    val data: StateFlow<GreenhouseData> =
        validated.map { (data) -> data }
            .stateIn(viewModelScope, whileSubscribed, GreenhouseData())

    val bufferedCount: StateFlow<Int> =
        repo.bufferedCount.stateIn(viewModelScope, whileSubscribed, 0)

    val recentBuffered: StateFlow<List<ReadingRecord>> =
        repo.recentBuffered.stateIn(viewModelScope, whileSubscribed, emptyList())

    val pendingSyncCount: StateFlow<Int> =
        repo.pendingSyncCount.stateIn(viewModelScope, whileSubscribed, 0)

    /** true = vinculado, false = sin vincular, null = aún cargando */
    val linked: StateFlow<Boolean?> =
        repo.linked.stateIn(viewModelScope, whileSubscribed, null)

    // Muestrea el PMIC del teléfono y adapta la frecuencia de refresco (3 s normal / 10 s eco)
    val phoneEnergy: StateFlow<PhoneEnergyInfo> = flow {
        while (true) {
            val sample = energyMonitor.sample()
            emit(sample)
            delay(sample.refreshIntervalSec.seconds)
        }
    }.stateIn(viewModelScope, whileSubscribed, PhoneEnergyInfo())

    private val linkAndNet = combine(
        repo.internet,
        repo.linked,
        repo.retryState,
    ) { internet, linked, retry ->
        Triple(internet, linked, retry)
    }

    val connection: StateFlow<ConnectionInfo> = combine(
        linkAndNet,
        validated,
        repo.serverOffset,
        phoneEnergy,
    ) { (internet, linked, retry), valState, offset, _ ->
        val lastSeen = valState.data.lastSeen
        when {
            retry is RetryState.Retrying -> ConnectionInfo(
                status = DeviceStatus.RECONNECTING,
                retryAttempt = retry.attempt,
                retryInSeconds = retry.secondsRemaining,
                retryReason = retry.reason,
            )
            !internet -> ConnectionInfo(DeviceStatus.NO_INTERNET)
            !linked -> ConnectionInfo(DeviceStatus.NOT_LINKED)
            lastSeen == null -> ConnectionInfo(DeviceStatus.WAITING)
            else -> {
                val serverNow = System.currentTimeMillis() + offset
                val age = ((serverNow - lastSeen) / 1000).coerceAtLeast(0)
                if (age <= Limits.ONLINE_WINDOW_SEC) {
                    ConnectionInfo(DeviceStatus.ONLINE, age)
                } else {
                    ConnectionInfo(DeviceStatus.OFFLINE, age)
                }
            }
        }
    }.stateIn(viewModelScope, whileSubscribed, ConnectionInfo())

    // ---------- Control ----------

    fun setManual(device: String, on: Boolean) = repo.setManual(device, on)
    fun setAuto(device: String) = repo.setAuto(device)
    fun saveThresholds(temp: Double, hum: Double) {
        viewModelScope.launch {
            repo.setThresholds(temp, hum)
        }
    }

    // ---------- Vinculación ----------

    private val _pairing = MutableStateFlow<PairingUi>(PairingUi.Idle)
    val pairing: StateFlow<PairingUi> = _pairing.asStateFlow()

    fun pair() {
        viewModelScope.launch {
            _pairing.value = PairingUi.Working
            repo.createAndLinkDevice()
                .onSuccess { _pairing.value = PairingUi.Ready(it) }
                .onFailure {
                    _pairing.value = PairingUi.Error(
                        "No se pudo vincular el dispositivo. " +
                            "Revisa tu conexión, que el acceso con correo esté habilitado " +
                            "y las reglas de Realtime Database en Firebase. " +
                            "(${it.message ?: "error desconocido"})",
                    )
                }
        }
    }

    fun unlink() {
        viewModelScope.launch {
            repo.unlink()
            _pairing.value = PairingUi.Idle
        }
    }

    fun dismissCode() {
        _pairing.value = PairingUi.Idle
    }

    companion object {
        fun factory(uid: String, appContext: Context) = viewModelFactory {
            initializer { GreenhouseViewModel(uid, appContext) }
        }
    }
}