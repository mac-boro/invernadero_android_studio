package com.example.invernadero.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import kotlin.time.Duration.Companion.seconds

/** Escucha un nodo y emite su valor convertido a [type] (null si no existe). */
private fun <T : Any> DatabaseReference.observe(type: Class<T>): Flow<T?> = callbackFlow {
    val listener = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) {
            try {
                trySend(s.getValue(type))
            } catch (e: Exception) {
                close(e)
            }
        }

        override fun onCancelled(e: DatabaseError) {
            close(e.toException())
        }
    }
    addValueEventListener(listener)
    awaitClose { removeEventListener(listener) }
}

class GreenhouseRepository(
    private val uid: String,
    private val appContext: Context,
) {
    private val db = FirebaseDatabase.getInstance()
    private val ref = db.getReference("greenhouses/$uid")
    private val linkRef = db.getReference("links/$uid")
    private val localDb = LocalBufferDatabase.getInstance(appContext)
    private val bufferDao = localDb.readingBufferDao()
    private val pendingDao = localDb.pendingCommandDao()
    private val syncMutex = Mutex()

    @Volatile
    private var firebaseConnected: Boolean = false

    init {
        ref.keepSynced(true)
        linkRef.keepSynced(true)
    }

    private val _retryState = MutableStateFlow<RetryState>(RetryState.Connected)
    val retryState: StateFlow<RetryState> = _retryState.asStateFlow()

    /**
     * Reintenta la suscripción al listener de Firebase con espera progresiva
     * (backoff exponencial: 2, 4, 8, 16, 32, 60 s) cuando falla o se cancela.
     */
    private fun <T : Any> DatabaseReference.observeWithRetry(
        type: Class<T>,
        reportRetry: Boolean = false,
    ): Flow<T?> = flow {
        var attempt = 0
        emitAll(
            observe(type)
                .onEach {
                    attempt = 0
                    if (reportRetry) {
                        _retryState.value = RetryState.Connected
                    }
                }
                .retryWhen { cause, _ ->
                    attempt += 1
                    val waitSeconds = DataIntegrity.backoffSeconds(attempt)
                    for (remaining in waitSeconds downTo 1) {
                        if (reportRetry) {
                            _retryState.value = RetryState.Retrying(
                                attempt = attempt,
                                secondsRemaining = remaining,
                                reason = cause.message,
                            )
                        }
                        delay(1.seconds)
                    }
                    true
                },
        )
    }

    // ---------- Lectura ----------

    val bufferedCount: Flow<Int> = bufferDao.observeCount(uid)

    val recentBuffered: Flow<List<ReadingRecord>> = bufferDao.observeRecent(uid, limit = 5)

    val pendingSyncCount: Flow<Int> = pendingDao.observeCount(uid)

    val validatedData: Flow<ValidatedGreenhouseState> = flow {
        val cached = bufferDao.getLatest(uid)?.toGreenhouseData()
        var previousValid = cached ?: GreenhouseData()
        if (cached != null) {
            emit(ValidatedGreenhouseState(data = cached))
        }

        ref.observeWithRetry(GreenhouseData::class.java, reportRetry = true)
            .map { it ?: GreenhouseData() }
            .collect { raw ->
                val validated = DataIntegrity.validate(raw, previousValid)
                if (validated.integrity != IntegrityStatus.CORRUPTED) {
                    previousValid = validated.data
                    if (hasAnyReading(validated.data)) {
                        bufferDao.appendCircular(
                            ReadingRecord.fromValidated(uid, validated),
                            Limits.LOCAL_BUFFER_CAPACITY,
                        )
                    }
                }
                emit(validated)
            }
    }

    private fun hasAnyReading(d: GreenhouseData): Boolean =
        (d.air.temp != null) || (d.air.hum != null) || (d.soil.temp != null) || (d.soil.hum != null)

    /** ¿Hay un ESP32 vinculado a este usuario? */
    val linked: Flow<Boolean> =
        linkRef.observeWithRetry(String::class.java)
            .map { !it.isNullOrEmpty() }

    /** ¿Tiene el teléfono conexión con Firebase? Sincroniza pendientes al reconectar. */
    val internet: Flow<Boolean> =
        db.getReference(".info/connected")
            .observeWithRetry(Boolean::class.javaObjectType)
            .map { it ?: false }
            .onEach { connected ->
                firebaseConnected = connected
                if (connected) {
                    syncPendingCommands()
                }
            }

    /** Diferencia (ms) entre el reloj del servidor y el del teléfono. */
    val serverOffset: Flow<Long> =
        db.getReference(".info/serverTimeOffset")
            .observeWithRetry(Long::class.javaObjectType)
            .map { it ?: 0L }

    // ---------- Comandos ----------

    // device = "fan" o "irrigation"
    fun setManual(device: String, on: Boolean) {
        ref.child(device).updateChildren(mapOf("manual" to true, "cmd" to on))
    }

    fun setAuto(device: String) {
        ref.child(device).child("manual").setValue(false)
    }

    /**
     * Envía los umbrales a Firebase si hay conexión; si no hay red (o falla el envío),
     * los guarda en Room (`pending_commands`) y programa `PendingSyncWorker` para
     * sincronizarlos automáticamente en cuanto vuelva internet.
     *
     * @return `true` si se envió a la nube, `false` si quedó en cola local.
     */
    suspend fun setThresholds(temp: Double, hum: Double): Boolean {
        val cleanTemp = DataIntegrity.clampTempThreshold(temp)
        val cleanHum = DataIntegrity.clampHumThreshold(hum)
        val checksum = DataIntegrity.configChecksum(cleanTemp, cleanHum)

        if (isNetworkAvailable() && firebaseConnected) {
            val sent = runCatching {
                ref.child("config")
                    .setValue(buildConfigMap(cleanTemp, cleanHum, checksum))
                    .await()
            }
            if (sent.isSuccess) {
                pendingDao.clearForUser(uid)
                return true
            }
        }

        pendingDao.replacePendingThresholds(
            PendingCommand(
                uid = uid,
                tempThreshold = cleanTemp,
                humThreshold = cleanHum,
                checksum = checksum,
            ),
        )
        PendingSyncWorker.enqueue(appContext, uid)
        return false
    }

    suspend fun syncPendingCommands() {
        syncMutex.withLock {
            val pending = pendingDao.getAll(uid)
            if (pending.isEmpty()) return
            for (cmd in pending) {
                val sent = runCatching {
                    ref.child("config")
                        .setValue(
                            buildConfigMap(
                                tempThreshold = cmd.tempThreshold,
                                humThreshold = cmd.humThreshold,
                                checksum = cmd.checksum,
                            ),
                        )
                        .await()
                }
                if (sent.isFailure) {
                    PendingSyncWorker.enqueue(appContext, uid)
                    break
                }
                pendingDao.deleteById(cmd.id)
            }
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ---------- Vinculación del ESP32 ----------

    /**
     * Crea una cuenta de Firebase exclusiva para el ESP32 y la vincula a este usuario.
     * Devuelve el "código de vinculación" (dueño;correo;contraseña) que se pega en el ESP32.
     *
     * La cuenta se crea con una segunda instancia de FirebaseApp para NO cerrar
     * la sesión del usuario actual.
     */
    suspend fun createAndLinkDevice(): Result<String> = runCatching {
        val email = "esp-${randomString(8).lowercase()}@devices.invernadero.app"
        val password = randomString(20)

        val secondaryAuth = FirebaseAuth.getInstance(secondaryApp())
        val deviceUser = secondaryAuth.createUserWithEmailAndPassword(email, password)
            .await().user ?: error("No se obtuvo el UID del dispositivo")

        var linkWritten = false
        try {
            linkRef.setValue(deviceUser.uid).await()
            linkWritten = true
            ref.child("lastSeen").removeValue().await()   // así la app muestra "Esperando al ESP32"
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                if (linkWritten) {
                    runCatching { linkRef.removeValue().await() }
                }
                runCatching { deviceUser.delete().await() }
            }
            throw t
        } finally {
            secondaryAuth.signOut()
        }

        "$uid;$email;$password"
    }

    suspend fun unlink() {
        runCatching {
            linkRef.removeValue().await()
            ref.child("lastSeen").removeValue().await()
        }
    }

    private fun secondaryApp(): FirebaseApp =
        try {
            FirebaseApp.getInstance(SECONDARY_APP)
        } catch (e: IllegalStateException) {
            FirebaseApp.initializeApp(appContext, FirebaseApp.getInstance().options, SECONDARY_APP)
        }

    private fun randomString(n: Int): String {
        // Sin caracteres ambiguos (0/O, 1/l/I) y sin ';' para no romper el código de vinculación
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        val rnd = SecureRandom()
        return (1..n).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }

    internal companion object {
        private const val SECONDARY_APP = "device-provisioning"

        fun buildConfigMap(
            tempThreshold: Double,
            humThreshold: Double,
            checksum: String,
        ): Map<String, Any?> = mapOf(
            "tempThreshold" to tempThreshold,
            "humThreshold" to humThreshold,
            "checksum" to checksum,
            "updatedAt" to ServerValue.TIMESTAMP,
            "ackChecksum" to null,
            "ackAt" to null,
        )
    }
}