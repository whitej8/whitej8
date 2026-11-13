package com.pillcheck.data.local

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.DayOfWeek

/** MONDAY = bit 0 .. SUNDAY = bit 6. */
object DayMask {
    fun encode(days: Set<DayOfWeek>): Int =
        days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }

    fun decode(mask: Int): Set<DayOfWeek> =
        DayOfWeek.entries.filterTo(LinkedHashSet()) { mask and (1 shl (it.value - 1)) != 0 }

    val ALL: Int = encode(DayOfWeek.entries.toSet())
}

object FloatArrayCodec {
    fun encode(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach(buffer::putFloat)
        return buffer.array()
    }

    fun decode(bytes: ByteArray): FloatArray {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buffer.float }
    }
}
