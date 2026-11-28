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
        is String, is Boolean, is Int, is Long, is Double -> value
        is Float -> value.toDouble()
        is Number -> value.toDouble()
        is Enum<*> -> value.name
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (key, nested) -> put(key.toString(), toJson(nested)) }
        }
        is Iterable<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
        is Array<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
        else -> value.toString()
    }
}
