package com.maniramesh.beacon

import java.net.MalformedURLException
import java.net.URL

/**
 * Settings for [Beacon]. Create one with [Builder]:
 *
 * ```
 * BeaconConfig.Builder("https://collect.example.com/v1/batch")
 *     .header("Authorization", "Bearer $key")
 *     .batchSize(20)
 *     .build()
 * ```
 *
 * To send events somewhere other than an HTTP endpoint, pass your own
 * [EventUploader] with [Builder.uploader] instead of an endpoint.
 */
public class BeaconConfig private constructor(builder: Builder) {

    public val endpoint: String? = builder.endpoint
    public val headers: Map<String, String> = builder.headers.toMap()
    public val batchSize: Int = builder.batchSize
    public val flushIntervalMillis: Long = builder.flushIntervalMillis
    public val maxQueueSize: Int = builder.maxQueueSize
    public val flushOnBackground: Boolean = builder.flushOnBackground
    public val gzip: Boolean = builder.gzip
    public val logLevel: LogLevel = builder.logLevel
    public val uploader: EventUploader? = builder.uploader

    public class Builder @JvmOverloads constructor(internal val endpoint: String? = null) {
        internal val headers = linkedMapOf<String, String>()
        internal var batchSize = DEFAULT_BATCH_SIZE
        internal var flushIntervalMillis = DEFAULT_FLUSH_INTERVAL_MS
        internal var maxQueueSize = DEFAULT_MAX_QUEUE_SIZE
        internal var flushOnBackground = true
        internal var gzip = true
        internal var logLevel = LogLevel.Warn
        internal var uploader: EventUploader? = null

        /** Adds a header to every upload request, e.g. an API key. */
        public fun header(name: String, value: String): Builder = apply { headers[name] = value }

        /** Events per upload request. An upload is also scheduled once this many are queued. */
        public fun batchSize(size: Int): Builder = apply { batchSize = size }

        /** How often queued events are flushed while the app is in the foreground. */
        public fun flushInterval(millis: Long): Builder = apply { flushIntervalMillis = millis }

        /** Oldest events are dropped once more than this many are waiting. */
        public fun maxQueueSize(size: Int): Builder = apply { maxQueueSize = size }

        /** Flush as soon as the app goes to the background. On by default. */
        public fun flushOnBackground(enabled: Boolean): Builder = apply { flushOnBackground = enabled }

        /** Gzip request bodies. On by default; turn off if your server can't decode them. */
        public fun gzip(enabled: Boolean): Builder = apply { gzip = enabled }

        public fun logLevel(level: LogLevel): Builder = apply { logLevel = level }

        /** Sends batches with your own code instead of the built-in HTTP uploader. */
        public fun uploader(uploader: EventUploader): Builder = apply { this.uploader = uploader }

        public fun build(): BeaconConfig {
            require(endpoint != null || uploader != null) { "Set an endpoint or a custom uploader" }
            if (uploader == null) endpoint?.let { checkEndpoint(it) }
            require(batchSize in 1..MAX_BATCH_SIZE) { "batchSize must be in 1..$MAX_BATCH_SIZE, was $batchSize" }
            require(maxQueueSize >= batchSize) { "maxQueueSize ($maxQueueSize) must be at least batchSize ($batchSize)" }
            require(flushIntervalMillis >= MIN_FLUSH_INTERVAL_MS) {
                "flushInterval must be at least $MIN_FLUSH_INTERVAL_MS ms, was $flushIntervalMillis"
            }
            return BeaconConfig(this)
        }
    }

    public enum class LogLevel { None, Error, Warn, Debug }

    private companion object {
        const val DEFAULT_BATCH_SIZE = 20
        const val MAX_BATCH_SIZE = 500
        const val DEFAULT_FLUSH_INTERVAL_MS = 30_000L
        const val MIN_FLUSH_INTERVAL_MS = 1_000L
        const val DEFAULT_MAX_QUEUE_SIZE = 1_000

        // Fail at build() with a clear message rather than with a MalformedURLException
        // from initialize() or a ClassCastException on the first upload.
        fun checkEndpoint(endpoint: String) {
            val url = try {
                URL(endpoint)
            } catch (e: MalformedURLException) {
                throw IllegalArgumentException("endpoint is not a valid URL: $endpoint", e)
            }
            require(url.protocol == "https" || url.protocol == "http") {
                "endpoint must be an http or https URL, was $endpoint"
            }
            require(!url.host.isNullOrEmpty()) { "endpoint has no host: $endpoint" }
        }
    }
}
