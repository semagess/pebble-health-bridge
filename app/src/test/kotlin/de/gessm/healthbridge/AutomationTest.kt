package de.gessm.healthbridge

import de.gessm.healthbridge.core.Automation
import de.gessm.healthbridge.core.HealthType
import de.gessm.healthbridge.core.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationTest {
    private val now = 1_800_000_000L

    private fun decode(vararg extras: Pair<String, String>, nonce: Int = 1) =
        Protocol.decode(Automation.toItem(mapOf(*extras), now, nonce), "automation-x", "automation", now).single()

    @Test
    fun typeByNameOrCode() {
        assertEquals(HealthType.HYDRATION.code, decode("type" to "hydration", "value" to "250").typeCode)
        assertEquals(HealthType.HYDRATION.code, decode("type" to "HYDRATION", "value" to "250").typeCode)
        assertEquals(HealthType.RESTING_HEART_RATE.code, decode("type" to "resting-heart-rate", "value" to "55").typeCode)
        assertEquals(HealthType.WEIGHT.code, decode("type" to "10", "value" to "72500").typeCode)
    }

    @Test
    fun valuesAreRoundedAndChecked() {
        val item = decode("type" to "body_temperature", "value" to "3685,4")
        assertEquals(3685, item.value1)
        assertNull(item.error)
        assertTrue(decode("type" to "hydration", "value" to "0").error!!.contains("outside"))
    }

    @Test
    fun timeDurationSubtractAndAutomatic() {
        val item = decode(
            "type" to "steps", "value" to "1200", "end" to "${now - 60}", "duration" to "900",
            "subtract" to "true", "automatic" to "1",
        )
        assertEquals(now - 60, item.endSec)
        assertEquals(900L, item.durationSec)
        assertTrue(item.subtract && item.automatic)
        assertEquals(now, decode("type" to "hydration", "value" to "250").endSec)
    }

    @Test
    fun twoSendsAreTwoEntries() {
        val a = decode("type" to "hydration", "value" to "250", nonce = 1)
        val b = decode("type" to "hydration", "value" to "250", nonce = 2)
        assertNotEquals(a.id, b.id)
    }

    @Test
    fun unreadableExtrasAreRejected() {
        for (extras in listOf(
            mapOf("value" to "250"),
            mapOf("type" to "beer", "value" to "500"),
            mapOf("type" to "hydration"),
            mapOf("type" to "hydration", "value" to "a lot"),
            mapOf("type" to "hydration", "value" to "250", "end" to "-5"),
        )) {
            try {
                Automation.toItem(extras, now, 1)
                throw AssertionError("accepted $extras")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertNull(decode("type" to "sleep", "duration" to "28800").error)
    }
}
