package com.maniramesh.beacon.internal

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.maniramesh.beacon.BeaconConfig
import com.maniramesh.beacon.internal.pipeline.EventPipeline
import com.maniramesh.beacon.internal.store.SqliteEventStore
import com.maniramesh.beacon.internal.upload.HttpEventUploader
import com.maniramesh.beacon.internal.upload.WorkManagerUploadScheduler
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.URL
import java.util.UUID

/**
 * Everything [com.maniramesh.beacon.Beacon] holds once initialised: the
 * pipeline, the user's identity and the foreground flush timer.
 */
internal class BeaconRuntime(
    val pipeline: EventPipeline,
    private val identity: IdentityStore,
    private val config: BeaconConfig,
    private val scope: CoroutineScope,
    private val logger: Logger,
    private val clock: () -> Long = System::currentTimeMillis,
) : DefaultLifecycleObserver {

    private var flushTimer: Job? = null

    // Copy-on-write: track() reads it without locking, writers swap in a new map.
    @Volatile
    private var superProperties: Map<String, Any?> = emptyMap()
    private val superPropertiesLock = Any()

    val isOptedOut: Boolean get() = identity.optedOut

    fun track(name: String, properties: Map<String, Any?>) {
        if (identity.optedOut) {
            logger.debug("Opted out; ignoring '$name'")
            return
        }
        val trimmedName = name.trim()
        // Event properties win over super properties with the same name.
        val merged = superProperties.let { if (it.isEmpty()) properties.toMap() else it + properties }
        EventValidator.validate(trimmedName, merged)?.let { problem ->
            logger.warn("Ignoring event '$name': $problem")
            return
        }
        pipeline.enqueue(
            Event(
                id = UUID.randomUUID().toString(),
                name = trimmedName,
                properties = merged,
                timestamp = clock(),
                anonymousId = identity.anonymousId,
                userId = identity.userId,
            ),
        )
    }

    fun identify(userId: String?) {
        identity.userId = userId
    }

    fun register(properties: Map<String, Any?>) {
        synchronized(superPropertiesLock) { superProperties = superProperties + properties }
    }

    fun unregister(name: String) {
        synchronized(superPropertiesLock) { superProperties = superProperties - name }
    }

    fun reset() {
        identity.reset()
        synchronized(superPropertiesLock) { superProperties = emptyMap() }
    }

    fun setOptedOut(optedOut: Boolean) {
        if (identity.optedOut == optedOut) return
        identity.optedOut = optedOut
        if (optedOut) {
            // Don't send anything tracked before the user said no.
            pipeline.clear()
            logger.debug("Opted out of tracking")
        } else {
            logger.debug("Opted back in to tracking")
        }
    }

    fun flush() {
        if (!identity.optedOut) pipeline.requestFlush()
    }

    override fun onStart(owner: LifecycleOwner) {
        flushTimer?.cancel()
        flushTimer = scope.launch {
            while (isActive) {
                delay(config.flushIntervalMillis)
                flush()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        flushTimer?.cancel()
        flushTimer = null
        if (config.flushOnBackground) flush()
    }

    companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        fun create(context: Context, config: BeaconConfig): BeaconRuntime {
            val appContext = context.applicationContext
            val logger = LogcatLogger(config.logLevel)

            // Anything that slips past the try/catch blocks below would otherwise reach
            // the thread's uncaught-exception handler and crash the host app.
            val crashGuard = CoroutineExceptionHandler { _, e -> logger.error("Unexpected error in Beacon", e) }

            // One thread for writes keeps events in the order they were tracked.
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + crashGuard)

            val uploader = config.uploader ?: HttpEventUploader(
                endpoint = URL(requireNotNull(config.endpoint)),
                headers = config.headers,
                // Built on first upload, off the main thread: getPackageInfo() is an IPC
                // call and initialize() usually runs in Application.onCreate.
                contextJson = lazy { DeviceContext.toJson(appContext) },
                gzip = config.gzip,
            )

            val identity = IdentityStore(appContext)

            val pipeline = EventPipeline(
                store = SqliteEventStore(appContext),
                uploader = uploader,
                scheduler = WorkManagerUploadScheduler(appContext),
                serializer = JsonEventSerializer(),
                batchSize = config.batchSize,
                maxQueueSize = config.maxQueueSize,
                scope = scope,
                logger = logger,
                isEnabled = { !identity.optedOut },
            )

            val runtime = BeaconRuntime(pipeline, identity, config, scope, logger)

            // Lifecycle observers must be added on the main thread.
            scope.launch(Dispatchers.Main) {
                ProcessLifecycleOwner.get().lifecycle.addObserver(runtime)
            }
            if (identity.optedOut) {
                // In case the process died before an earlier optOut() finished clearing.
                pipeline.clear()
            } else {
                // Pick up anything left over from a previous run.
                pipeline.requestFlush()
            }
            return runtime
        }
    }
}
