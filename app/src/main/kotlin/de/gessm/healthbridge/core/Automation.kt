package de.gessm.healthbridge.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Entries from automation apps (Tasker, MacroDroid, Home Assistant, ...) arrive as broadcast
 * intents with text extras. They are turned into the same 24-byte items as data from the watch,
 * so validation, corrections and the outbox work the same way.
 */
object Automation {
    const val ACTION = "de.gessm.healthbridge.ADD"
    const val SOURCE_PREFIX = "automation-"

    fun isAutomation(source: String) = source.startsWith(SOURCE_PREFIX)

    /** Throws IllegalArgumentException if an extra cannot be read. Value limits are checked later. */
    fun toItem(extras: Map<String, String>, nowSec: Long, nonce: Int): ByteArray {
        val typeArg = extras["type"]?.trim().orEmpty()
        require(typeArg.isNotEmpty()) { "type is missing" }
        val type = typeArg.toIntOrNull()?.let { HealthType.fromCode(it) }
            ?: HealthType.entries.firstOrNull { it.name.equals(typeArg.replace('-', '_'), ignoreCase = true) }
            ?: throw IllegalArgumentException("unknown type $typeArg")

        fun number(name: String): Long? {
            val text = extras[name]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val d = text.replace(',', '.').toDoubleOrNull()
            require(d != null && d.isFinite() && abs(d) < 4_000_000_000.0) { "$name is not a number: $text" }
            return Math.round(d)
        }
        fun flag(name: String) = extras[name]?.trim()?.lowercase() in setOf("true", "1", "yes")

        val value = number("value") ?: if (type == HealthType.SLEEP) 0 else throw IllegalArgumentException("value is missing")
        val end = number("end") ?: nowSec
        val duration = number("duration") ?: 0
        require(end in 1..0xFFFF_FFFFL) { "end is not a Unix time in seconds" }
        require(duration in 0..0xFFFF_FFFFL) { "duration is out of range" }
        require(value in Int.MIN_VALUE..Int.MAX_VALUE) { "value is out of range" }

        val op = (if (flag("subtract")) Protocol.OP_SUBTRACT else Protocol.OP_ADD) or
            (if (flag("automatic")) Protocol.FLAG_AUTOMATIC else 0)
        return ByteBuffer.allocate(Protocol.ITEM_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .put(Protocol.VERSION.toByte())
            .put(op.toByte())
            .putShort(type.code.toShort())
            .putInt(end.toInt())
            .putInt(duration.toInt())
            .putInt(value.toInt())
            .putInt((number("value2") ?: 0).toInt())
            .putInt(nonce) // makes two identical entries two entries
            .array()
    }
}
