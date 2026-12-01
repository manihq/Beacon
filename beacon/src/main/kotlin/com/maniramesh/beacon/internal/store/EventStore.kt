package com.maniramesh.beacon.internal.store

import com.maniramesh.beacon.QueuedEvent

/** Persistent FIFO queue of events waiting to be uploaded. */
internal interface EventStore {
    suspend fun insert(event: QueuedEvent)

    /** Oldest events first, at most [limit]. Doesn't remove them. */
    suspend fun peek(limit: Int): List<QueuedEvent>

    suspend fun delete(ids: List<String>)

    suspend fun count(): Int

    /** Drops the oldest events so that at most [maxSize] remain. */
    suspend fun trimTo(maxSize: Int)

    /** Removes every event. */
    suspend fun clear()
}
