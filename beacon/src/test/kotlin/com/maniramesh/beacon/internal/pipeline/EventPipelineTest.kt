package com.maniramesh.beacon.internal.pipeline

import com.maniramesh.beacon.EventUploader
import com.maniramesh.beacon.QueuedEvent
import com.maniramesh.beacon.UploadResult
import com.maniramesh.beacon.internal.Event
import com.maniramesh.beacon.internal.Logger
import com.maniramesh.beacon.internal.store.EventStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executor

class EventPipelineTest {

    private val store = InMemoryStore()
    private val uploader = ScriptedUploader()
    private var scheduled = 0

    // Unconfined runs enqueue() synchronously, which keeps the tests deterministic.
    private fun pipeline(
        batchSize: Int = 3,
        maxQueueSize: Int = 100,
        maxEventBytes: Int = EventPipeline.MAX_EVENT_BYTES,
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
        serializer: EventSerializer = EventSerializer { event -> event.name },
        isEnabled: () -> Boolean = { true },
    ) = EventPipeline(
        store = store,
        uploader = uploader,
        scheduler = { scheduled++ },
        serializer = serializer,
        batchSize = batchSize,
        maxQueueSize = maxQueueSize,
        scope = scope,
        logger = SilentLogger,
        maxEventBytes = maxEventBytes,
        isEnabled = isEnabled,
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
    fun `splits a rejected batch and still delivers the good events`() = runBlocking {
        val pipeline = pipeline(batchSize = 2)
        listOf("a", "b", "c").forEach { pipeline.enqueue(event(it)) }
        uploader.results += UploadResult.Rejected("HTTP 400")

        val result = pipeline.uploadPending()

        assertEquals(UploadResult.Success, result)
        assertEquals(listOf(listOf("a", "b"), listOf("a"), listOf("b"), listOf("c")), uploader.sentBatches)
        assertEquals(listOf("a", "b", "c"), uploader.delivered)
        assertEquals(0, store.count())
    }

    @Test
    fun `drops only the event the server keeps rejecting`() = runBlocking {
        val pipeline = pipeline(batchSize = 8)
        val names = listOf("a", "b", "c", "d", "e", "f", "g", "h")
        names.forEach { pipeline.enqueue(event(it)) }
        uploader.rejectIf = { batch -> "f" in batch }

        val result = pipeline.uploadPending()

        assertEquals(UploadResult.Success, result)
        assertEquals(names - "f", uploader.delivered)
        assertEquals(0, store.count())
    }

    @Test
    fun `a retry while splitting keeps the undelivered events`() = runBlocking {
        val pipeline = pipeline(batchSize = 4)
        listOf("a", "b", "c", "d").forEach { pipeline.enqueue(event(it)) }
        // Whole batch rejected, first half accepted, second half hits a 503.
        uploader.results += listOf(UploadResult.Rejected("HTTP 400"), UploadResult.Success, UploadResult.Retry)

        val result = pipeline.uploadPending()

        assertEquals(UploadResult.Retry, result)
        assertEquals(listOf("a", "b"), uploader.delivered)
        assertEquals(listOf("c", "d"), store.peek(10).map { it.json })
    }

    @Test
    fun `serialises on the calling thread so later changes don't leak in`() {
        val pending = mutableListOf<Runnable>()
        val deferred = CoroutineScope(Executor { pending += it }.asCoroutineDispatcher())
        val pipeline = pipeline(scope = deferred, serializer = { event -> event.properties["tags"].toString() })
        val tags = mutableListOf("one")

        pipeline.enqueue(event("a", mapOf("tags" to tags)))
        tags += "two" // the caller keeps using its list after track()
        pending.forEach { it.run() }

        assertEquals(listOf("[one]"), runBlocking { store.peek(10).map { it.json } })
    }

    @Test
    fun `ignores events over the size limit`() = runBlocking {
        val pipeline = pipeline(maxEventBytes = 4)
        pipeline.enqueue(event("tiny"))
        pipeline.enqueue(event("too-big"))

        assertEquals(listOf("tiny"), store.peek(10).map { it.json })
    }

    @Test
    fun `an event that can't be serialised doesn't break the queue`() = runBlocking {
        val pipeline = pipeline(serializer = { event -> if (event.name == "bad") error("boom") else event.name })
        pipeline.enqueue(event("bad"))
        pipeline.enqueue(event("good"))

        assertEquals(listOf("good"), store.peek(10).map { it.json })
    }

    @Test
    fun `a stack overflow while serialising doesn't escape to the caller`() = runBlocking {
        val pipeline = pipeline(serializer = { event -> if (event.name == "bad") throw StackOverflowError() else event.name })
        pipeline.enqueue(event("bad"))
        pipeline.enqueue(event("good"))

        assertEquals(listOf("good"), store.peek(10).map { it.json })
    }

    @Test
    fun `clear empties the queue`() = runBlocking {
        val pipeline = pipeline()
        listOf("a", "b").forEach { pipeline.enqueue(event(it)) }

        pipeline.clear()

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

    @Test
    fun `an event tracked just before opting out is not stored`() = runBlocking {
        // track() on one thread passed its opt-out check, then optOut() on another
        // thread set the flag and queued clear() before track() queued its write.
        val pending = mutableListOf<Runnable>()
        val deferred = CoroutineScope(Executor { pending += it }.asCoroutineDispatcher())
        var optedOut = false
        val pipeline = pipeline(scope = deferred, isEnabled = { !optedOut })

        optedOut = true
        pipeline.clear()
        pipeline.enqueue(event("a"))
        pending.toList().forEach { it.run() }

        assertEquals(0, store.count())
    }

    @Test
    fun `a failing store doesn't escape from requestFlush`() {
        val broken = object : EventStore by store {
            override suspend fun count(): Int = throw IllegalStateException("database is locked")
        }
        var uncaught: Throwable? = null
        val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, e -> uncaught = e }
        val pipeline = EventPipeline(
            store = broken,
            uploader = uploader,
            scheduler = { scheduled++ },
            serializer = { it.name },
            batchSize = 3,
            maxQueueSize = 100,
            scope = CoroutineScope(Dispatchers.Unconfined + handler),
            logger = SilentLogger,
        )

        pipeline.requestFlush()

        assertEquals(null, uncaught)
        assertEquals(0, scheduled)
    }

    private var nextTimestamp = 0L

    private fun event(name: String, properties: Map<String, Any?> = emptyMap()) = Event(
        id = "id-$name",
        name = name,
        properties = properties,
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

    override suspend fun clear() {
        events.clear()
    }
}

private class ScriptedUploader : EventUploader {
    val results = ArrayDeque<UploadResult>()
    val sentBatches = mutableListOf<List<String>>()
    val delivered = mutableListOf<String>()
    var failWith: Exception? = null
    var rejectIf: (List<String>) -> Boolean = { false }

    override suspend fun upload(events: List<QueuedEvent>): UploadResult {
        failWith?.let { throw it }
        val batch = events.map { it.json }
        sentBatches += batch
        val result = results.removeFirstOrNull()
            ?: if (rejectIf(batch)) UploadResult.Rejected("HTTP 400") else UploadResult.Success
        if (result == UploadResult.Success) delivered += batch
        return result
    }
}

private object SilentLogger : Logger {
    override fun debug(message: String) = Unit
    override fun warn(message: String) = Unit
    override fun error(message: String, throwable: Throwable?) = Unit
}
