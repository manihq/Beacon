package com.maniramesh.beacon.internal

import com.maniramesh.beacon.internal.pipeline.EventSerializer
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal class JsonEventSerializer : EventSerializer {

    override fun serialize(event: Event): String = JSONObject().apply {
        put("id", event.id)
        put("event", event.name)
        put("timestamp", event.timestamp)
        put("anonymousId", event.anonymousId)
        event.userId?.let { put("userId", it) }
        put("properties", toJson(event.properties, depth = 0))
    }.toString()

    /**
     * Maps Kotlin values onto JSON. Unknown types fall back to their `toString()`.
     *
     * [depth] counts the containers (maps, lists, arrays) around [value]. Past
     * [MAX_DEPTH] the event is refused: deeper nesting is almost always a
     * mistake, and a list or map that contains itself would otherwise recurse
     * until the thread runs out of stack and crash the app.
     */
    private fun toJson(value: Any?, depth: Int): Any = when (value) {
        null -> JSONObject.NULL
        is String, is Boolean, is Int, is Long -> value
        is Byte -> value.toInt()
        is Short -> value.toInt()
        // JSON has no NaN or Infinity; org.json throws on them, which used to lose the whole event.
        is Double -> if (value.isFinite()) value else JSONObject.NULL
        is Float -> if (value.isFinite()) value.toDouble() else JSONObject.NULL
        is Number -> value.toDouble().let { if (it.isFinite()) it else JSONObject.NULL }
        is Char -> value.toString()
        is Enum<*> -> value.name
        // Date.toString() is locale- and timezone-dependent ("Mon Dec 14 07:44:00 IST 2026"),
        // which a backend can't parse reliably. java.time types need no case: their
        // toString() is already ISO-8601.
        is Date -> isoUtc(value.time)
        is Calendar -> isoUtc(value.timeInMillis)
        is Map<*, *> -> JSONObject().apply {
            checkDepth(depth)
            value.forEach { (key, nested) -> put(key.toString(), toJson(nested, depth + 1)) }
        }
        is Iterable<*> -> JSONArray().apply {
            checkDepth(depth)
            value.forEach { put(toJson(it, depth + 1)) }
        }
        is Array<*> -> JSONArray().apply {
            checkDepth(depth)
            value.forEach { put(toJson(it, depth + 1)) }
        }
        // Every primitive array is listed: one that fell through to toString()
        // would be sent as something like "[F@1b6d3586".
        is IntArray -> JSONArray().apply { value.forEach { put(it) } }
        is LongArray -> JSONArray().apply { value.forEach { put(it) } }
        is ShortArray -> JSONArray().apply { value.forEach { put(it.toInt()) } }
        is ByteArray -> JSONArray().apply { value.forEach { put(it.toInt()) } }
        is DoubleArray -> JSONArray().apply { value.forEach { put(toJson(it, depth + 1)) } }
        is FloatArray -> JSONArray().apply { value.forEach { put(toJson(it, depth + 1)) } }
        is BooleanArray -> JSONArray().apply { value.forEach { put(it) } }
        is CharArray -> JSONArray().apply { value.forEach { put(it.toString()) } }
        else -> value.toString()
    }

    private fun checkDepth(depth: Int) {
        // depth 0 is the properties map itself, so this allows MAX_DEPTH levels inside it.
        require(depth <= MAX_DEPTH) {
            "properties are nested more than $MAX_DEPTH levels deep (or a list or map contains itself)"
        }
    }

    // SimpleDateFormat isn't thread-safe, so each call gets its own.
    // (java.time would need API 26 or core library desugaring; minSdk is 21.)
    private fun isoUtc(epochMillis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(epochMillis))

    internal companion object {
        const val MAX_DEPTH = 10
    }
}
