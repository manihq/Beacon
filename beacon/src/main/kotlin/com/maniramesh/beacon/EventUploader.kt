package com.maniramesh.beacon

/**
 * Sends a batch of events to a backend. The built-in implementation POSTs JSON
 * to [BeaconConfig.endpoint]; implement this to use something else, e.g. an
 * existing API client or a third-party SDK.
 *
 * Called from a background thread. Never called concurrently.
 */
public fun interface EventUploader {
    public suspend fun upload(events: List<QueuedEvent>): UploadResult
}

/**
 * An event waiting to be uploaded.
 *
 * @property id unique id, safe to use for de-duplication on the server.
 * @property json the event serialised as a JSON object.
 * @property createdAt when the event was tracked, in epoch milliseconds.
 */
public class QueuedEvent(
    public val id: String,
    public val json: String,
    public val createdAt: Long,
) {
    override fun toString(): String = "QueuedEvent(id=$id)"
}

public sealed interface UploadResult {
    /** The batch was accepted. It's removed from the queue. */
    public data object Success : UploadResult

    /** A temporary failure (offline, timeout, 5xx). The batch stays queued and is retried later. */
    public data object Retry : UploadResult

    /** The server will never accept this batch (e.g. 400). It's dropped so it doesn't block the queue. */
    public data class Rejected(val reason: String) : UploadResult
}
