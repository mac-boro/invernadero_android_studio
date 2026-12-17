package com.example.invernadero.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Sincroniza comandos de configuración guardados en Room cuando el teléfono
 * recupera la conexión a internet, incluso si la app se cerró mientras estaba offline.
 */
class PendingSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val uid = inputData.getString(KEY_UID) ?: return Result.success()
        val currentUser = FirebaseAuth.getInstance().currentUser
        if (currentUser == null || currentUser.uid != uid) {
            return Result.success()
        }

        val dao = LocalBufferDatabase.getInstance(applicationContext).pendingCommandDao()
        val pending = dao.getAll(uid)
        if (pending.isEmpty()) return Result.success()

        val configRef = FirebaseDatabase.getInstance().getReference("greenhouses/$uid/config")
        for (cmd in pending) {
            val sent = runCatching {
                configRef.setValue(
                    GreenhouseRepository.buildConfigMap(
                        tempThreshold = cmd.tempThreshold,
                        humThreshold = cmd.humThreshold,
                        checksum = cmd.checksum,
                    ),
                ).await()
            }
            if (sent.isFailure) {
                return Result.retry()
            }
            dao.deleteById(cmd.id)
        }
        return Result.success()
    }

    companion object {
        private const val KEY_UID = "uid"

        fun enqueue(context: Context, uid: String) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<PendingSyncWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_UID to uid))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "sync_pending_$uid",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
