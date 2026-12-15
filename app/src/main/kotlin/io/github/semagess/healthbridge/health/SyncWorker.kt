package io.github.semagess.healthbridge.health

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.Record
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.semagess.healthbridge.core.Entry
import io.github.semagess.healthbridge.core.EntryState
import io.github.semagess.healthbridge.core.HealthType
import io.github.semagess.healthbridge.data.BridgeDb
import kotlinx.coroutines.CancellationException

/** Writes everything that waits in the outbox to Health Connect. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        sync()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Health Connect is updating, rate limited or not reachable. The data stays in the outbox.
        Log.w(TAG, "Sync failed, trying again later", e)
        Result.retry()
    }

    private suspend fun sync() {
        val context = applicationContext
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return
        val client = HealthConnectClient.getOrCreate(context)
        val db = BridgeDb.get(context)
        val granted = client.permissionController.getGrantedPermissions()
        val types = HealthType.entries.filter { writePermission(it) in granted }.map { it.code }

        while (true) {
            val batch = db.pending(EntryState.PENDING_WRITE, types, BATCH_SIZE)
            if (batch.isEmpty()) break
            write(client, db, batch)
        }
        while (true) {
            val batch = db.pending(EntryState.PENDING_DELETE, types, BATCH_SIZE)
            if (batch.isEmpty()) break
            batch.groupBy { RecordMapper.recordClass(HealthType.fromCode(it.typeCode)!!) }
                .forEach { (recordClass, entries) ->
                    client.deleteRecords(recordClass, emptyList(), entries.map { it.id })
                    db.markDeleted(entries)
                }
        }
    }

    private suspend fun write(client: HealthConnectClient, db: BridgeDb, batch: List<Entry>) {
        val records = mutableListOf<Pair<Entry, Record>>()
        for (entry in batch) {
            try {
                records += entry to RecordMapper.toRecord(entry)
            } catch (e: IllegalArgumentException) {
                db.markFailed(entry, e.message ?: "invalid value")
            }
        }
        if (records.isEmpty()) return
        try {
            client.insertRecords(records.map { it.second })
            db.markWritten(records.map { it.first })
        } catch (e: IllegalArgumentException) {
            // One bad record rejects the whole batch, so find it.
            Log.w(TAG, "Batch rejected, writing one by one", e)
            for ((entry, record) in records) {
                try {
                    client.insertRecords(listOf(record))
                    db.markWritten(listOf(entry))
                } catch (e: IllegalArgumentException) {
                    db.markFailed(entry, e.message ?: "rejected by Health Connect")
                }
            }
        }
    }

    companion object {
        private const val TAG = "HealthBridge"
        private const val BATCH_SIZE = 200

        fun writePermission(type: HealthType): String =
            HealthPermission.getWritePermission(RecordMapper.recordClass(type))

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "sync",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().build(),
            )
        }
    }
}
