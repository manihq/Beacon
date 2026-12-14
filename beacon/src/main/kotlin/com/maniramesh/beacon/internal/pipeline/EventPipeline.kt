package com.maniramesh.beacon.internal.pipeline

import com.maniramesh.beacon.EventUploader
import com.maniramesh.beacon.QueuedEvent
import com.maniramesh.beacon.UploadResult
import com.maniramesh.beacon.internal.Event
import com.maniramesh.beacon.internal.Logger
import com.maniramesh.beacon.internal.store.EventStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Turns an event into the JSON stored and sent for it. */
internal fun interface EventSerializer {
    fun serialize(event: Event): String
}

/** Asks for an upload to happen soon, when the device is online. */
internal fun interface UploadScheduler {
    fun scheduleUpload()
}

/**
 * The heart of the SDK: events go into the [store] and come out in batches
 * through the [uploader].
 *
 * Writes run on [scope], which should be single-threaded so events keep their
 * order. Uploads run on the caller's coroutine (the WorkManager worker) and are
 * serialised by a mutex, so a manual flush and a scheduled one never send the
 * same batch twice.
 */
internal class EventPipeline(
    private val store: EventStore,
    private val uploader: EventUploader,
    private val scheduler: UploadScheduler,
    private val serializer: EventSerializer,
    private val batchSize: Int,
    private val maxQueueSize: Int,
    private val scope: CoroutineScope,
    private val logger: Logger,
    private val maxEventBytes: Int = MAX_EVENT_BYTES,
    private val isEnabled: () -> Boolean = { true },
) {
    private val uploadLock = Mutex()

    fun enqueue(event: Event) {
        // Serialise on the caller's thread so the stored event is a snapshot:
        // if the caller mutates a list or map after track() returns, the change
        // can't leak into the event or race with a background read.
        // track() runs on the app's own threads, so nothing thrown here may escape:
        // an analytics call must never crash the app. StackOverflowError is an Error,
        // not an Exception, so it's caught explicitly as a last line of defence.
        val json = try {
            serializer.serialize(event)
        } catch (e: Exception) {
            logger.error("Couldn't serialise event '${event.name}'", e)
            return
        } catch (e: StackOverflowError) {
            logger.error("Couldn't serialise event '${event.name}': properties are nested too deeply", e)
            return
        }
        val size = json.toByteArray(Charsets.UTF_8).size
        if (size > maxEventBytes) {
            logger.warn("Ignoring event '${event.name}': $size bytes is over the $maxEventBytes byte limit")
            return
        }

        scope.launch {
            // Checked again here, on the write thread: track() checks the opt-out
            // flag before serialising, so an optOut() on another thread can land in
            // between. Without this the event would be stored after optOut()'s
            // clear() had already run, and uploaded despite the user saying no.
            if (!isEnabled()) {
                logger.debug("Opted out; not storing '${event.name}'")
                return@launch
            }
            try {
                store.insert(QueuedEvent(event.id, json, event.timestamp))
                store.trimTo(maxQueueSize)
                logger.debug("Queued '${event.name}'")
                if (store.count() >= batchSize) scheduler.scheduleUpload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Couldn't store event '${event.name}'", e)
            }
        }
    }

    /** Schedules an upload if anything is waiting. */
    fun requestFlush() {
        scope.launch {
            try {
                if (store.count() > 0) scheduler.scheduleUpload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A broken database or a WorkManager that isn't initialised must not crash the app.
                logger.error("Couldn't schedule an upload", e)
            }
        }
    }

    /** Deletes every queued event, e.g. when the user opts out. Runs after any pending writes. */
    fun clear() {
        scope.launch {
            try {
                store.clear()
                logger.debug("Cleared the event queue")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Couldn't clear the event queue", e)
            }
        }
    }

    /**
     * Uploads everything in the queue, batch by batch. Stops at the first
     * batch that should be retried later.
     */
    suspend fun uploadPending(): UploadResult = uploadLock.withLock { drain() }

    private suspend fun drain(): UploadResult {
        var batch = store.peek(batchSize)
        while (batch.isNotEmpty()) {
            if (send(batch) == UploadResult.Retry) return UploadResult.Retry
            batch = store.peek(batchSize)
        }
        return UploadResult.Success
    }

    /**
     * Uploads [batch]. When the server rejects it, the batch is split in half
     * and each half is sent again, so one malformed event only costs itself
     * and not the up to `batchSize - 1` good events sent alongside it. Only a
     * single rejected event is dropped.
     *
     * Returns [UploadResult.Retry] if any part needs retrying; parts already
     * accepted (or dropped) have been removed from the store by then.
     */
    private suspend fun send(batch: List<QueuedEvent>): UploadResult {
        return when (val result = attempt(batch)) {
            UploadResult.Success -> {
                store.delete(batch.map { it.id })
                logger.debug("Uploaded ${batch.size} events")
                result
            }
            UploadResult.Retry -> result
            is UploadResult.Rejected -> {
                if (batch.size == 1) {
                    store.delete(listOf(batch[0].id))
                    logger.warn("Dropped event ${batch[0].id}: ${result.reason}")
                    result
                } else {
                    logger.debug("Batch of ${batch.size} rejected (${result.reason}); splitting it to find the bad events")
                    val middle = batch.size / 2
                    if (send(batch.subList(0, middle)) == UploadResult.Retry) return UploadResult.Retry
                    if (send(batch.subList(middle, batch.size)) == UploadResult.Retry) return UploadResult.Retry
                    UploadResult.Success
                }
            }
        }
    }

    private suspend fun attempt(batch: List<QueuedEvent>): UploadResult = try {
        uploader.upload(batch)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn("Upload failed: ${e.message}")
        UploadResult.Retry
    }

    internal companion object {
        /** Bigger events are almost always a mistake (a whole response body as a property, say). */
        const val MAX_EVENT_BYTES = 32 * 1024
    }
}
