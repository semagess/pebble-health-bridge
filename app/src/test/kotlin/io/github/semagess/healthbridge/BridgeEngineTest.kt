package io.github.semagess.healthbridge

import io.github.semagess.healthbridge.core.AppState
import io.github.semagess.healthbridge.core.BridgeEngine
import io.github.semagess.healthbridge.core.Entry
import io.github.semagess.healthbridge.core.EntryState
import io.github.semagess.healthbridge.core.EntryStore
import io.github.semagess.healthbridge.core.HealthType
import io.github.semagess.healthbridge.core.Protocol
import io.github.semagess.healthbridge.health.RecordMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZoneId
import java.time.ZonedDateTime

private val BERLIN = ZoneId.of("Europe/Berlin")
private const val APP = "0d791d89-bfef-4989-a402-6e5737263d1c"

class BridgeEngineTest {
    private class MemoryStore(var appState: AppState = AppState.ALLOWED) : EntryStore {
        val entries = linkedMapOf<String, Entry>()
        override fun <T> transaction(block: () -> T) = block()
        override fun touchApp(uuid: String) = appState
        override fun insertIfNew(entry: Entry) = entries.putIfAbsent(entry.id, entry) == null
        override fun update(entry: Entry) {
            entries[entry.id] = entry
        }

        override fun additions(appUuid: String, typeCode: Int, fromSec: Long, toSec: Long) =
            entries.values.reversed().filter {
                it.appUuid == appUuid && it.typeCode == typeCode && it.endSec in fromSec until toSec &&
                    !it.subtract && it.value1 > 0 &&
                    it.state in setOf(EntryState.PENDING_WRITE, EntryState.SYNCED)
            }.sortedByDescending { it.endSec }
    }

    private var counter = 0
    private val store = MemoryStore()
    private val noon = ZonedDateTime.of(2026, 12, 15, 12, 0, 0, 0, BERLIN).toEpochSecond()
    private val engine = BridgeEngine(store, { BERLIN }, { noon + 12 * 3600 })

    private fun item(
        value: Int,
        op: Int = Protocol.OP_ADD,
        type: Int = HealthType.HYDRATION.code,
        end: Long = noon,
        duration: Int = 0,
        value2: Int = 0,
        version: Int = 1,
    ): ByteArray = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        .put(version.toByte()).put(op.toByte()).putShort(type.toShort())
        .putInt(end.toInt()).putInt(duration).putInt(value).putInt(value2).putInt(counter++).array()

    private fun ingest(vararg items: ByteArray) =
        engine.ingest(APP, "watch", items.fold(ByteArray(0)) { a, b -> a + b })

    private val drinks get() = store.entries.values.filter { !it.subtract }

    @Test
    fun repeatedBatchIsStoredOnce() {
        val batch = item(250) + item(250)
        assertEquals(2, ingest(batch).stored)
        assertEquals(0, ingest(batch).stored)
        assertEquals(500, drinks.sumOf { it.value1 })
    }

    @Test
    fun repeatedCorrectionIsAppliedOnce() {
        val correction = item(50, Protocol.OP_SUBTRACT, end = noon + 5)
        ingest(item(250), correction)
        ingest(correction)
        assertEquals(200, drinks.single().value1)
        assertEquals(2L, drinks.single().version)
    }

    @Test
    fun correctionReducesNewestFirstAndDeletesWhatWasWritten() {
        ingest(item(300, end = noon), item(100, end = noon + 60))
        store.entries.replaceAll { _, e -> e.copy(written = true, state = EntryState.SYNCED) }
        ingest(item(150, Protocol.OP_SUBTRACT, end = noon + 120))
        assertEquals(listOf(250, 0), drinks.map { it.value1 })
        assertEquals(listOf(EntryState.PENDING_WRITE, EntryState.PENDING_DELETE), drinks.map { it.state })
    }

    @Test
    fun unwrittenEntryReducedToZeroIsNeverWritten() {
        ingest(item(50), item(50, Protocol.OP_SUBTRACT))
        assertEquals(EntryState.DONE, drinks.single().state)
    }

    @Test
    fun correctionLeavesOtherDaysAndTypesAlone() {
        val lastNight = ZonedDateTime.of(2026, 12, 14, 23, 59, 0, 0, BERLIN).toEpochSecond()
        ingest(item(500, end = lastNight), item(80, type = HealthType.CAFFEINE.code))
        ingest(item(100, Protocol.OP_SUBTRACT))
        assertEquals(listOf(500, 80), drinks.map { it.value1 })
    }

    @Test
    fun blockedAppStoresNothing() {
        store.appState = AppState.BLOCKED
        assertEquals(0, ingest(item(250)).stored)
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun invalidItemsAreKeptAsFailedAndDoNotStopTheBatch() {
        ingest(
            item(0), item(250, type = 999), item(250, version = 2), item(250, end = 1000),
            item(70, Protocol.OP_SUBTRACT, HealthType.WEIGHT.code), item(0, type = HealthType.SLEEP.code),
            item(120, type = HealthType.BLOOD_PRESSURE.code, value2 = 0), item(250),
        )
        val states = store.entries.values.map { it.state }
        assertEquals(List(7) { EntryState.FAILED } + EntryState.PENDING_WRITE, states)
    }

    @Test
    fun futureTimeIsMovedToNow() {
        ingest(item(250, end = noon + 13 * 3600))
        assertEquals(noon + 12 * 3600, drinks.single().endSec)
    }

    @Test
    fun readsWhatTheWatchLibraryWrites() {
        val bytes = javaClass.getResourceAsStream("/watch_sample.bin")!!.readBytes()
        val now = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4).toLong() + 60
        val items = Protocol.decode(bytes, APP, "watch", now)
        assertEquals(listOf(250, 50, 300, 200), items.map { it.value1 })
        assertEquals(listOf(false, true, false, false), items.map { it.subtract })
        items.forEach { assertNull(it.error) }
        assertEquals(4, items.map { it.id }.toSet().size)
    }

    @Test
    fun sameItemFromAnotherAppGetsAnotherId() {
        val raw = item(250)
        fun id(app: String) = Protocol.decode(raw, app, "watch", noon).single().id
        assertNotEquals(id("a"), id("b"))
    }

    /** The limits in [HealthType] must not be wider than those of Health Connect. */
    @Test
    fun everyTypeMapsToARecordAtBothLimits() {
        for (type in HealthType.entries) {
            for (value in listOf(type.range.first, type.range.last)) {
                ingest(item(value, type = type.code, duration = if (type.interval) 600 else 0, value2 = 80))
                val entry = store.entries.values.last()
                assertNull("$type $value: ${entry.error}", entry.error)
                val record = RecordMapper.toRecord(entry, BERLIN)
                assertEquals(RecordMapper.recordClass(type), record::class)
                assertEquals(entry.id, record.metadata.clientRecordId)
            }
        }
    }
}
