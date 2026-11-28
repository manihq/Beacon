package com.maniramesh.beacon.internal

internal data class Event(
    val id: String,
    val name: String,
    val properties: Map<String, Any?>,
    val timestamp: Long,
    val anonymousId: String,
    val userId: String?,
)

internal object EventValidator {
    const val MAX_NAME_LENGTH = 128
    const val MAX_PROPERTIES = 100

    /** Returns why the event is invalid, or `null` if it's fine. */
    fun validate(name: String, properties: Map<String, Any?>): String? = when {
        name.isBlank() -> "name is blank"
        name.length > MAX_NAME_LENGTH -> "name is longer than $MAX_NAME_LENGTH characters"
        properties.size > MAX_PROPERTIES -> "more than $MAX_PROPERTIES properties"
        else -> null
    }
}
