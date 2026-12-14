package com.maniramesh.beacon.internal.upload

import com.maniramesh.beacon.EventUploader
import com.maniramesh.beacon.QueuedEvent
import com.maniramesh.beacon.UploadResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPOutputStream

/**
 * POSTs a batch as JSON:
 *
 * ```json
 * { "sentAt": 1732800000000, "context": { ... }, "batch": [ { ...event }, ... ] }
 * ```
 *
 * Uses [HttpURLConnection] so the SDK adds no networking dependency to the app.
 */
internal class HttpEventUploader(
    private val endpoint: URL,
    private val headers: Map<String, String>,
    private val contextJson: Lazy<String>,
    private val gzip: Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
) : EventUploader {

    override suspend fun upload(events: List<QueuedEvent>): UploadResult = withContext(Dispatchers.IO) {
        val body = buildBody(events).toByteArray(Charsets.UTF_8)
        val connection = endpoint.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (gzip) connection.setRequestProperty("Content-Encoding", "gzip")
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }

            val stream: OutputStream = if (gzip) GZIPOutputStream(connection.outputStream) else connection.outputStream
            stream.use { it.write(body) }

            classifyResponse(connection.responseCode)
        } catch (e: IOException) {
            UploadResult.Retry
        } finally {
            connection.disconnect()
        }
    }

    // Events are stored already serialised, so the batch is assembled by
    // concatenation instead of parsing every event back into a JSON tree.
    private fun buildBody(events: List<QueuedEvent>): String = buildString {
        append("{\"sentAt\":").append(clock())
        append(",\"context\":").append(contextJson.value)
        append(",\"batch\":[")
        events.forEachIndexed { index, event ->
            if (index > 0) append(',')
            append(event.json)
        }
        append("]}")
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}

/**
 * 2xx is success. 408 and 429 mean "try again later", as do 5xx errors.
 *
 * 401 and 403 are retried too: they mean the API key is wrong, expired or
 * revoked, which is a problem with the app's configuration rather than with
 * the events. Dropping on them would silently wipe the queue until the key is
 * fixed; keeping them means they go out once it is (bounded by `maxQueueSize`).
 *
 * Any other 4xx means the batch itself is bad, and retrying won't help.
 */
internal fun classifyResponse(code: Int): UploadResult = when (code) {
    in 200..299 -> UploadResult.Success
    401, 403, 408, 429 -> UploadResult.Retry
    in 400..499 -> UploadResult.Rejected("HTTP $code")
    else -> UploadResult.Retry
}
