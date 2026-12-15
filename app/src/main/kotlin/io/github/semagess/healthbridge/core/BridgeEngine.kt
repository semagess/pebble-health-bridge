package io.github.semagess.healthbridge.core

import java.time.Instant
import java.time.ZoneId

enum class EntryState { PENDING_WRITE, SYNCED, PENDING_DELETE, DONE, FAILED }

enum class AppState { WAITING, ALLOWED, BLOCKED }

data class Entry(
    val id: String,
    val appUuid: String,
    val typeCode: Int,
    val subtract: Boolean,
    val automatic: Boolean,
    val endSec: Long,
    val durationSec: Long,
    val value1: Int,
    val value2: Int,
    /** Goes up with every correction, so Health Connect replaces the older record. */
    val version: Long,
    /** True once the record may exist in Health Connect. */
    val written: Boolean,
    val state: EntryState,
    val error: String?,
)

interface EntryStore {
    fun <T> transaction(block: () -> T): T

    /** Returns the state of the app and creates it as [AppState.WAITING] if it is new. */
    fun touchApp(uuid: String): AppState

    /** Returns false if an entry with this id exists already. */
    fun insertIfNew(entry: Entry): Boolean
    fun update(entry: Entry)

    /** Additions of one app and type with [fromSec] <= end < [toSec] and an amount left, newest first. */
    fun additions(appUuid: String, typeCode: Int, fromSec: Long, toSec: Long): List<Entry>
}

/** Turns watch items into stored entries. No Android classes, so it runs in plain JVM tests. */
class BridgeEngine(
    private val store: EntryStore,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    data class Result(val stored: Int, val appState: AppState)

    /** When this returns, the data is stored and the Pebble app can discard its copy. */
    fun ingest(appUuid: String, watch: String, data: ByteArray): Result = store.transaction {
        val appState = store.touchApp(appUuid)
        val stored = if (appState == AppState.BLOCKED) {
            0
        } else {
            Protocol.decode(data, appUuid, watch, nowSec()).count { ingestItem(appUuid, it) }
        }
        Result(stored, appState)
    }

    private fun ingestItem(appUuid: String, item: WatchItem): Boolean {
        val entry = Entry(
            id = item.id,
            appUuid = appUuid,
            typeCode = item.typeCode,
            subtract = item.subtract,
            automatic = item.automatic,
            endSec = item.endSec,
            durationSec = item.durationSec,
            value1 = item.value1,
            value2 = item.value2,
            version = 1,
            written = false,
            state = when {
                item.error != null -> EntryState.FAILED
                item.subtract -> EntryState.DONE
                else -> EntryState.PENDING_WRITE
            },
            error = item.error,
        )
        val isNew = store.insertIfNew(entry)
        if (isNew && item.error == null && item.subtract) applySubtraction(entry)
        return isNew
    }

    /**
     * Health Connect has no negative amounts. A correction therefore reduces the newest
     * additions of the same local day, and removes those that reach zero.
     */
    private fun applySubtraction(correction: Entry) {
        val zoneId = zone()
        val day = Instant.ofEpochSecond(correction.endSec).atZone(zoneId).toLocalDate()
        val from = day.atStartOfDay(zoneId).toEpochSecond()
        val to = day.plusDays(1).atStartOfDay(zoneId).toEpochSecond()
        var rest = correction.value1
        for (entry in store.additions(correction.appUuid, correction.typeCode, from, to)) {
            if (rest <= 0) break
            val cut = minOf(rest, entry.value1)
            val left = entry.value1 - cut
            rest -= cut
            store.update(
                entry.copy(
                    value1 = left,
                    version = entry.version + 1,
                    state = when {
                        left > 0 -> EntryState.PENDING_WRITE
                        entry.written -> EntryState.PENDING_DELETE
                        else -> EntryState.DONE
                    },
                ),
            )
        }
    }
}
