package com.pillcheck.data.local

import com.pillcheck.domain.PillMatchDetail
import org.json.JSONArray
import org.json.JSONObject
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

/**
 * Per-pill match detail is stored as JSON rather than its own table: it is written once, read
 * only by the Result and History screens, and never queried by field.
 */
object MatchDetailCodec {
    fun encode(details: List<PillMatchDetail>): String? {
        if (details.isEmpty()) return null
        val array = JSONArray()
        details.forEach { d ->
            array.put(
                JSONObject().apply {
                    put("medId", d.medId ?: JSONObject.NULL)
                    put("medName", d.medName ?: JSONObject.NULL)
                    put("expected", d.expected)
                    put("detected", d.detected)
                    put("verdict", d.verdict.name)
                },
            )
        }
        return array.toString()
    }

    fun decode(json: String?): List<PillMatchDetail> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                PillMatchDetail(
                    medId = o.optString("medId").takeIf { it.isNotBlank() && it != "null" },
                    medName = o.optString("medName").takeIf { it.isNotBlank() && it != "null" },
                    expected = o.optInt("expected"),
                    detected = o.optInt("detected"),
                    verdict = runCatching {
                        PillMatchDetail.Verdict.valueOf(o.optString("verdict"))
                    }.getOrDefault(PillMatchDetail.Verdict.UNKNOWN),
                )
            }
        }.getOrDefault(emptyList())
    }
}
