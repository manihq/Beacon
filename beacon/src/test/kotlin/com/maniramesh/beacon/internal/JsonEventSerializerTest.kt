package com.maniramesh.beacon.internal

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonEventSerializerTest {

    private val serializer = JsonEventSerializer()

    @Test
    fun `writes the event envelope`() {
        val json = JSONObject(serializer.serialize(event(mapOf("items" to 3))))

        assertEquals("id-1", json.getString("id"))
        assertEquals("checkout_started", json.getString("event"))
        assertEquals(42L, json.getLong("timestamp"))
        assertEquals("anon", json.getString("anonymousId"))
        assertFalse(json.has("userId"))
        assertEquals(3, json.getJSONObject("properties").getInt("items"))
    }

    @Test
    fun `non-finite numbers become null instead of losing the event`() {
        val props = JSONObject(
            serializer.serialize(
                event(mapOf("nan" to Double.NaN, "inf" to Float.POSITIVE_INFINITY, "nested" to listOf(Double.NEGATIVE_INFINITY))),
            ),
        ).getJSONObject("properties")

        assertTrue(props.isNull("nan"))
        assertTrue(props.isNull("inf"))
        assertTrue(props.getJSONArray("nested").isNull(0))
    }

    @Test
    fun `small integer types stay integers`() {
        val props = JSONObject(serializer.serialize(event(mapOf("byte" to 7.toByte(), "short" to 300.toShort()))))
            .getJSONObject("properties")

        assertEquals("7", props.get("byte").toString())
        assertEquals("300", props.get("short").toString())
    }

    @Test
    fun `maps, lists, arrays and enums are converted`() {
        val props = JSONObject(
            serializer.serialize(
                event(
                    mapOf(
                        "map" to mapOf("a" to 1),
                        "list" to listOf("x", "y"),
                        "ints" to intArrayOf(1, 2),
                        "level" to Level.High,
                        "char" to 'c',
                    ),
                ),
            ),
        ).getJSONObject("properties")

        assertEquals(1, props.getJSONObject("map").getInt("a"))
        assertEquals("y", props.getJSONArray("list").getString(1))
        assertEquals(2, props.getJSONArray("ints").getInt(1))
        assertEquals("High", props.getString("level"))
        assertEquals("c", props.getString("char"))
    }

    private enum class Level { High }

    private fun event(properties: Map<String, Any?>) = Event(
        id = "id-1",
        name = "checkout_started",
        properties = properties,
        timestamp = 42L,
        anonymousId = "anon",
        userId = null,
    )
}
