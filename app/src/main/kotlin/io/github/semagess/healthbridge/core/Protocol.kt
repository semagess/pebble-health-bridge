package io.github.semagess.healthbridge.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Wire format shared with watch/health_bridge.c, described in docs/PROTOCOL.md.
 * Type codes and units are public API for watchapps: add new ones, never change existing ones.
 */
enum class HealthType(
    val code: Int,
    /** Allowed range of the first value, in the integer unit of the protocol. */
    val range: IntRange,
    /** True if the type covers a time span. Health Connect then needs start < end. */
    val interval: Boolean,
    /** True if a later correction can take an amount away again. */
    val summable: Boolean = false,
) {
    HYDRATION(1, 1..100_000, interval = true, summable = true), // ml
    CAFFEINE(2, 1..10_000, interval = true, summable = true), // mg
    ENERGY_INTAKE(3, 1..100_000, interval = true, summable = true), // kcal
    WEIGHT(10, 1..1_000_000, interval = false), // g
    HEIGHT(11, 1..3_000, interval = false), // mm
    BODY_FAT(12, 0..10_000, interval = false), // 0.01 %
    BODY_TEMPERATURE(13, 2_000..5_000, interval = false), // 0.01 °C
    BLOOD_GLUCOSE(14, 1..5_000, interval = false), // 0.01 mmol/l
    BLOOD_PRESSURE(15, 20..200, interval = false), // systolic mmHg, value2 = diastolic mmHg
    HEART_RATE(20, 1..300, interval = false), // bpm
    RESTING_HEART_RATE(21, 1..300, interval = false), // bpm
    HRV_RMSSD(22, 100..20_000, interval = false), // 0.01 ms
    OXYGEN_SATURATION(23, 0..10_000, interval = false), // 0.01 %
    RESPIRATORY_RATE(24, 1..100_000, interval = false), // 0.01 breaths/min
    VO2_MAX(25, 1..10_000, interval = false), // 0.01 ml/(kg*min)
    STEPS(30, 1..1_000_000, interval = true, summable = true), // count
    DISTANCE(31, 1..1_000_000, interval = true, summable = true), // m
    FLOORS(32, 1..1_000_000, interval = true, summable = true), // count
    ELEVATION_GAINED(33, 1..1_000_000, interval = true, summable = true), // m
    ACTIVE_CALORIES(34, 1..1_000_000, interval = true, summable = true), // kcal
    TOTAL_CALORIES(35, 1..1_000_000, interval = true, summable = true), // kcal
    WHEELCHAIR_PUSHES(36, 1..1_000_000, interval = true, summable = true), // count
    SLEEP(40, 0..0, interval = true), // value unused, the duration counts
    EXERCISE(41, 0..200, interval = true), // Health Connect EXERCISE_TYPE_* constant
    ;

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): HealthType? = byCode[code]
    }
}

/** One decoded 24-byte item. [error] is set if the item must not be written. */
data class WatchItem(
    val id: String,
    val typeCode: Int,
    val subtract: Boolean,
    val automatic: Boolean,
    val endSec: Long,
    val durationSec: Long,
    val value1: Int,
    val value2: Int,
    val error: String?,
)

object Protocol {
    const val VERSION = 1
    const val ITEM_SIZE = 24

    /** Data logging tag and AppMessage key: ASCII "HBRG". */
    const val TAG = 0x48425247L

    const val OP_ADD = 0
    const val OP_SUBTRACT = 1
    const val FLAG_AUTOMATIC = 0x10

    private const val MIN_TIME = 1_577_836_800L // 2020-01-01
    private const val MAX_CLOCK_SKEW = 24 * 3600L
    private const val MAX_DURATION = 7 * 24 * 3600L

    fun decode(data: ByteArray, appUuid: String, watch: String, nowSec: Long): List<WatchItem> =
        (0 until data.size / ITEM_SIZE).map { i ->
            decodeItem(data.copyOfRange(i * ITEM_SIZE, (i + 1) * ITEM_SIZE), appUuid, watch, nowSec)
        }

    private fun decodeItem(raw: ByteArray, appUuid: String, watch: String, nowSec: Long): WatchItem {
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val version = buf.get().toInt() and 0xFF
        val opAndFlags = buf.get().toInt() and 0xFF
        val typeCode = buf.short.toInt() and 0xFFFF
        val end = buf.int.toLong() and 0xFFFFFFFFL
        val duration = buf.int.toLong() and 0xFFFFFFFFL
        val value1 = buf.int
        val value2 = buf.int
        // The last 4 bytes are a nonce and a counter. They only make the content hash unique.
        val op = opAndFlags and 0x0F
        val type = HealthType.fromCode(typeCode)

        val error = when {
            version != VERSION -> "unsupported protocol version $version"
            op != OP_ADD && op != OP_SUBTRACT -> "unknown operation $op"
            type == null -> "unknown type $typeCode"
            op == OP_SUBTRACT && !type.summable -> "${type.name} cannot be subtracted"
            value1 !in type.range -> "${type.name} value $value1 is outside ${type.range}"
            type == HealthType.BLOOD_PRESSURE && value2 !in 10..180 -> "diastolic value $value2 is outside 10..180"
            (type == HealthType.SLEEP || type == HealthType.EXERCISE) && duration == 0L -> "${type.name} needs a duration"
            duration > MAX_DURATION -> "duration is longer than 7 days"
            end < MIN_TIME || end > nowSec + MAX_CLOCK_SKEW -> "time $end is not plausible"
            else -> null
        }
        return WatchItem(
            id = contentId(raw, appUuid, watch),
            typeCode = typeCode,
            subtract = op == OP_SUBTRACT,
            automatic = opAndFlags and FLAG_AUTOMATIC != 0,
            endSec = minOf(end, nowSec), // Health Connect rejects times in the future
            durationSec = duration,
            value1 = value1,
            value2 = value2,
            error = error,
        )
    }

    /** The Pebble app can deliver a batch twice. The same bytes always give the same id. */
    private fun contentId(raw: ByteArray, appUuid: String, watch: String): String {
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update("$appUuid|$watch|".toByteArray())
            update(raw)
        }.digest()
        return "phb-" + digest.take(16).joinToString("") { "%02x".format(it) }
    }
}
