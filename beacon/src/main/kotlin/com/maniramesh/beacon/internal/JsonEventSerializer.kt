package com.maniramesh.beacon.internal

import com.maniramesh.beacon.internal.pipeline.EventSerializer
import org.json.JSONArray
import org.json.JSONObject

internal class JsonEventSerializer : EventSerializer {

    override fun serialize(event: Event): String = JSONObject().apply {
        put("id", event.id)
        put("event", event.name)
        put("timestamp", event.timestamp)
        put("anonymousId", event.anonymousId)
        event.userId?.let { put("userId", it) }
        put("properties", toJson(event.properties))
    }.toString()

    /** Maps Kotlin values onto JSON. Unknown types fall back to their `toString()`. */
    private fun toJson(value: Any?): Any = when (value) {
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
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (key, nested) -> put(key.toString(), toJson(nested)) }
        }
        is Iterable<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
        is Array<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
        is IntArray -> JSONArray().apply { value.forEach { put(it) } }
        is LongArray -> JSONArray().apply { value.forEach { put(it) } }
        is DoubleArray -> JSONArray().apply { value.forEach { put(toJson(it)) } }
        is BooleanArray -> JSONArray().apply { value.forEach { put(it) } }
        else -> value.toString()
    }
}
