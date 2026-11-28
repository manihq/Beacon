package com.maniramesh.beacon.internal.pipeline

import com.maniramesh.beacon.EventUploader
import com.maniramesh.beacon.QueuedEvent
import com.maniramesh.beacon.UploadResult
import com.maniramesh.beacon.internal.Event
import com.maniramesh.beacon.internal.Logger
import com.maniramesh.beacon.internal.store.EventStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class EventPipelineTest {

    private val store = InMemoryStore()
    private val uploader = ScriptedUploader()
    private var scheduled = 0

    // Unconfined runs enqueue() synchronously, which keeps the tests deterministic.
    private fun pipeline(batchSize: Int = 3, maxQueueSize: Int = 100) = EventPipeline(
        store = store,
        uploader = uploader,
        scheduler = { scheduled++ },
        serializer = { event -> event.name },
        batchSize = batchSize,
        maxQueueSize = maxQueueSize,
        scope = CoroutineScope(Dispatchers.Unconfined),
        logger = SilentLogger,
    )

    @Test
    fun `schedules an upload once a full batch is queued`() {
        val pipeline = pipeline(batchSize = 3)

        pipeline.enqueue(event("a"))
        pipeline.enqueue(event("b"))
        assertEquals(0, scheduled)

        pipeline.enqueue(event("c"))
        assertEquals(1, scheduled)
    }

    @Test
    fun `uploads the whole queue in batches, oldest first`() = runBlocking {
        val pipeline = pipeline(batchSize = 2)
        listOf("a", "b", "c", "d", "e").forEach { pipeline.enqueue(event(it)) }

        val result = pipeline.uploadPending()

        assertEquals(UploadResult.Success, result)
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d"), listOf("e")), uploader.sentBatches)
        assertEquals(0, store.count())
    }

    @Test
    fun `keeps events and stops when the server asks to retry`() = runBlocking {
        val pipeline = pipeline(batchSize = 2)
        listOf("a", "b", "c").forEach { pipeline.enqueue(event(it)) }
        uploader.results += UploadResult.Retry

        val result = pipeline.uploadPending()

        assertEquals(UploadResult.Retry, result)
        assertEquals(1, uploader.sentBatches.size)
        assertEquals(3, store.count())
    }

    @Test
    fun `drops a rejected batch and carries on`() = runBlocking {
        val pipeline = pipeline(batchSize = 2)
        listOf("a", "b", "c").forEach { pipeline.enqueue(event(it)) }
        uploader.results += UploadResult.Rejected("HTTP 400")

        val result = pipeline.uploadPending()

        assertEquals(UploadResult.Success, result)
        assertEquals(listOf(listOf("a", "b"), listOf("c")), uploader.sentBatches)
        assertEquals(0, store.count())
    }

    @Test
    fun `treats an exception from the uploader as a retry`() = runBlocking {
        val pipeline = pipeline()
        pipeline.enqueue(event("a"))
        uploader.failWith = IOException("offline")

        assertEquals(UploadResult.Retry, pipeline.uploadPending())
        assertEquals(1, store.count())
    }

    @Test
    fun `trims the oldest events when the queue is full`() = runBlocking {
        val pipeline = pipeline(batchSize = 2, maxQueueSize = 3)
        listOf("a", "b", "c", "d", "e").forEach { pipeline.enqueue(event(it)) }

        assertEquals(listOf("c", "d", "e"), store.peek(10).map { it.json })
    }

    @Test
    fun `flush only schedules when something is queued`() {
        val pipeline = pipeline()
        pipeline.requestFlush()
        assertEquals(0, scheduled)

        pipeline.enqueue(event("a"))
        pipeline.requestFlush()
        assertEquals(1, scheduled)
    }

    private var nextTimestamp = 0L

    private fun event(name: String) = Event(
        id = "id-$name",
        name = name,
        properties = emptyMap(),
        timestamp = nextTimestamp++,
        anonymousId = "anon",
        userId = null,
    )
}

private class InMemoryStore : EventStore {
    private val events = mutableListOf<QueuedEvent>()

    override suspend fun insert(event: QueuedEvent) {
        if (events.none { it.id == event.id }) events += event
    }

    override suspend fun peek(limit: Int) = events.take(limit)

    override suspend fun delete(ids: List<String>) {
        events.removeAll { it.id in ids }
    }

    override suspend fun count() = events.size

    override suspend fun trimTo(maxSize: Int) {
        while (events.size > maxSize) events.removeAt(0)
    }
}

private class ScriptedUploader : EventUploader {
    val results = ArrayDeque<UploadResult>()
    val sentBatches = mutableListOf<List<String>>()
    var failWith: Exception? = null

    override suspend fun upload(events: List<QueuedEvent>): UploadResult {
        failWith?.let { throw it }
        sentBatches += events.map { it.json }
        return results.removeFirstOrNull() ?: UploadResult.Success
    }
}

private object SilentLogger : Logger {
    override fun debug(message: String) = Unit
    override fun warn(message: String) = Unit
    override fun error(message: String, throwable: Throwable?) = Unit
}
