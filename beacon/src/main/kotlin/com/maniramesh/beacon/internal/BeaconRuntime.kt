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

    fun track(name: String, properties: Map<String, Any?>) {
        EventValidator.validate(name, properties)?.let { problem ->
            logger.warn("Ignoring event '$name': $problem")
            return
        }
        pipeline.enqueue(
            Event(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                properties = properties.toMap(),
                timestamp = clock(),
                anonymousId = identity.anonymousId,
                userId = identity.userId,
            ),
        )
    }

    fun identify(userId: String?) {
        identity.userId = userId
    }

    fun reset() {
        identity.reset()
    }

    fun flush() {
        pipeline.requestFlush()
    }

    override fun onStart(owner: LifecycleOwner) {
        flushTimer?.cancel()
        flushTimer = scope.launch {
            while (isActive) {
                delay(config.flushIntervalMillis)
                pipeline.requestFlush()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        flushTimer?.cancel()
        flushTimer = null
        if (config.flushOnBackground) pipeline.requestFlush()
    }

    companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        fun create(context: Context, config: BeaconConfig): BeaconRuntime {
            val appContext = context.applicationContext
            val logger = LogcatLogger(config.logLevel)

            // One thread for writes keeps events in the order they were tracked.
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

            val uploader = config.uploader ?: HttpEventUploader(
                endpoint = URL(requireNotNull(config.endpoint)),
                headers = config.headers,
                contextJson = DeviceContext.toJson(appContext),
                gzip = config.gzip,
            )

            val pipeline = EventPipeline(
                store = SqliteEventStore(appContext),
                uploader = uploader,
                scheduler = WorkManagerUploadScheduler(appContext),
                serializer = JsonEventSerializer(),
                batchSize = config.batchSize,
                maxQueueSize = config.maxQueueSize,
                scope = scope,
                logger = logger,
            )

            val runtime = BeaconRuntime(pipeline, IdentityStore(appContext), config, scope, logger)

            // Lifecycle observers must be added on the main thread.
            scope.launch(Dispatchers.Main) {
                ProcessLifecycleOwner.get().lifecycle.addObserver(runtime)
            }
            // Pick up anything left over from a previous run.
            pipeline.requestFlush()
            return runtime
        }
    }
}
