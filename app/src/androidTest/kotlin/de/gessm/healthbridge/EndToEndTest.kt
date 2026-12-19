package de.gessm.healthbridge

import android.os.ParcelFileDescriptor
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.gessm.healthbridge.core.AppState
import de.gessm.healthbridge.core.EntryState
import de.gessm.healthbridge.data.BridgeDb
import de.gessm.healthbridge.health.SyncWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant

/** Simulated Pebble app → PebbleKit → bridge → Health Connect. Needs the :simulator app installed. */
@RunWith(AndroidJUnit4::class)
class EndToEndTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = "0d791d89-bfef-4989-a402-6e5737263d1c"
    private val db = BridgeDb.get(context)
    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    private val now = System.currentTimeMillis() / 1000
    private var counter = 0

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes().decodeToString() }

    private fun item(op: Int, ml: Int): String =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .put(1).put(op.toByte()).putShort(1).putInt(now.toInt()).putInt(0)
            .putInt(ml).putInt(0).putInt(counter++).array().joinToString("") { "%02x".format(it) }

    private fun send(hex: String, message: Boolean = false) {
        // NEW_TASK | MULTIPLE_TASK: otherwise Android only brings a sender that is still open to the front.
        shell(
            "am start -W -f 0x18000000 -n de.gessm.healthbridge.simulator/.SendActivity " +
                "--es data $hex --ez message $message",
        )
    }

    private suspend fun waitFor(what: String, condition: suspend () -> Boolean) {
        val ok = withTimeoutOrNull(30_000) {
            while (!condition()) delay(250)
            true
        }
        assertTrue("$what. Entries: ${db.recent(20)}", ok == true)
    }

    private suspend fun amounts(): List<Int> = client.readRecords(
        ReadRecordsRequest(HydrationRecord::class, TimeRangeFilter.after(Instant.ofEpochSecond(now - 3600))),
    ).records.map { it.volume.inMilliliters.toInt() }.sorted()

    @Test
    fun drinksReachHealthConnect() = runBlocking {
        shell("pm grant ${context.packageName} android.permission.health.WRITE_HYDRATION")

        val drink = item(0, 250)
        send(drink)
        waitFor("stored, waiting for approval") { db.recent(9).singleOrNull()?.state == EntryState.PENDING_WRITE }
        delay(2_000)
        assertEquals(emptyList<Int>(), amounts())

        db.setAppState(app, AppState.ALLOWED)
        SyncWorker.enqueue(context)
        waitFor("written after approval") { amounts() == listOf(250) }

        val correction = item(1, 50)
        send(correction)
        waitFor("corrected") { amounts() == listOf(200) }

        send(drink + correction)
        send(item(0, 100), message = true)
        waitFor("repeat ignored, AppMessage accepted") { amounts() == listOf(100, 200) }

        send(item(1, 300))
        waitFor("removed") { amounts().isEmpty() }
    }

    /** Broadcast from the shell, like Tasker does. */
    @Test
    fun automationsNeedTheirKey() = runBlocking {
        shell("pm grant ${context.packageName} android.permission.health.WRITE_HYDRATION")
        val key = db.createAutomation("Tasker")
        fun broadcast(key: String, value: Int, subtract: Boolean = false) = shell(
            "am broadcast -a de.gessm.healthbridge.ADD -p ${context.packageName} " +
                "--es key $key --es type hydration --es value $value --es subtract $subtract",
        )
        broadcast("wrong-key", 111)
        broadcast(key, 150)
        waitFor("written") { amounts() == listOf(150) }
        broadcast(key, 150, subtract = true)
        waitFor("removed again") { amounts().isEmpty() }
    }
}
