package io.github.semagess.healthbridge

import android.util.Log
import io.github.semagess.healthbridge.core.AppState
import io.github.semagess.healthbridge.core.BridgeEngine
import io.github.semagess.healthbridge.core.Protocol
import io.github.semagess.healthbridge.data.BridgeDb
import io.github.semagess.healthbridge.health.SyncWorker
import io.rebble.pebblekit2.client.BasePebbleListenerService
import io.rebble.pebblekit2.client.DefaultPebbleInfoRetriever
import io.rebble.pebblekit2.common.model.DataLogSession
import io.rebble.pebblekit2.common.model.PebbleDictionary
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.ReceiveResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** The Pebble app binds this service when a watchapp that names the bridge sends data. */
class WatchListenerService : BasePebbleListenerService() {
    override val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun onDataLogReceived(
        watchappUUID: UUID,
        session: DataLogSession,
        data: ByteArray,
        itemsLeft: Long,
        watch: WatchIdentifier,
    ): ReceiveResult {
        // Other data logs of the same watchapp are none of our business, but must not be retried.
        if (session.tag != Protocol.TAG || session.itemSize != Protocol.ITEM_SIZE) return ReceiveResult.Ack
        return ingest(watchappUUID, watch, data)
    }

    override suspend fun onDataLogSessionFinished(
        watchappUUID: UUID,
        session: DataLogSession,
        watch: WatchIdentifier,
    ): ReceiveResult = ReceiveResult.Ack

    override suspend fun onMessageReceived(
        watchappUUID: UUID,
        data: PebbleDictionary,
        watch: WatchIdentifier,
    ): ReceiveResult {
        // Messages without our key belong to the PebbleKit JS part of the watchapp. A NACK would
        // reach the watch as a failed send, so they are acknowledged.
        val item = data[Protocol.TAG.toUInt()] as? PebbleDictionaryItem.Bytes ?: return ReceiveResult.Ack
        return ingest(watchappUUID, watch, item.value)
    }

    override fun onDestroy() {
        coroutineScope.cancel()
        super.onDestroy()
    }

    private fun ingest(app: UUID, watch: WatchIdentifier, data: ByteArray): ReceiveResult = try {
        val db = BridgeDb.get(this)
        val result = BridgeEngine(db).ingest(app.toString(), watch.value, data)
        if (result.appState != AppState.BLOCKED) {
            coroutineScope.launch { afterIngest(app, watch, result) }
        }
        ReceiveResult.Ack
    } catch (e: Exception) {
        Log.e("HealthBridge", "Could not store data", e)
        ReceiveResult.Nack // the Pebble app tries again
    }

    private suspend fun afterIngest(app: UUID, watch: WatchIdentifier, result: BridgeEngine.Result) {
        if (result.appState == AppState.ALLOWED) SyncWorker.enqueue(this)
        val db = BridgeDb.get(this)
        if (db.appName(app.toString()) == null) {
            lookUpName(app, watch)?.let { db.setAppName(app.toString(), it) }
        }
        if (result.appState == AppState.WAITING && result.stored > 0) {
            Notifications.askForApproval(this, app.toString(), db.appName(app.toString()))
        }
    }

    /** Only works while the watchapp is still open. */
    private suspend fun lookUpName(app: UUID, watch: WatchIdentifier): String? = try {
        withTimeoutOrNull(3_000) {
            DefaultPebbleInfoRetriever(this@WatchListenerService).getActiveApp(watch).firstOrNull()
        }?.takeIf { it.id == app }?.name
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("HealthBridge", "Could not look up the watchapp name", e)
        null
    }
}
