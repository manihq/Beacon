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
) {
    private val uploadLock = Mutex()

    fun enqueue(event: Event) {
        scope.launch {
            try {
                store.insert(QueuedEvent(event.id, serializer.serialize(event), event.timestamp))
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
            if (store.count() > 0) scheduler.scheduleUpload()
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
            val result = try {
                uploader.upload(batch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("Upload failed: ${e.message}")
                UploadResult.Retry
            }

            when (result) {
                UploadResult.Success -> {
                    store.delete(batch.map { it.id })
                    logger.debug("Uploaded ${batch.size} events")
                }
                is UploadResult.Rejected -> {
                    store.delete(batch.map { it.id })
                    logger.warn("Dropped ${batch.size} events: ${result.reason}")
                }
                UploadResult.Retry -> return result
            }
            batch = store.peek(batchSize)
        }
        return UploadResult.Success
    }
}
