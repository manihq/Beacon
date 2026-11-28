package com.maniramesh.beacon

import android.content.Context
import android.util.Log
import com.maniramesh.beacon.internal.BeaconRuntime
import com.maniramesh.beacon.internal.pipeline.EventPipeline

/**
 * Entry point of the SDK.
 *
 * ```
 * class App : Application() {
 *     override fun onCreate() {
 *         super.onCreate()
 *         Beacon.initialize(this, BeaconConfig.Builder("https://collect.example.com/v1/batch").build())
 *     }
 * }
 *
 * Beacon.track("checkout_started", mapOf("items" to 3, "total" to 1499.0))
 * ```
 *
 * All calls are cheap and safe from any thread: events are written to disk on a
 * background thread and uploaded in batches by WorkManager.
 */
public object Beacon {

    @Volatile
    private var runtime: BeaconRuntime? = null

    /**
     * Sets up the SDK. Call once, from `Application.onCreate`. Later calls are ignored.
     */
    @JvmStatic
    public fun initialize(context: Context, config: BeaconConfig) {
        synchronized(this) {
            if (runtime != null) {
                Log.w(TAG, "Beacon is already initialised; ignoring the second call")
                return
            }
            runtime = BeaconRuntime.create(context, config)
        }
    }

    /**
     * Records an event. Property values can be strings, numbers, booleans,
     * enums, lists and maps; anything else is sent as its `toString()`.
     */
    @JvmStatic
    @JvmOverloads
    public fun track(name: String, properties: Map<String, Any?> = emptyMap()) {
        requireRuntime()?.track(name, properties)
    }

    /** Attaches [userId] to every event tracked from now on. Pass `null` to clear it. */
    @JvmStatic
    public fun identify(userId: String?) {
        requireRuntime()?.identify(userId)
    }

    /** Clears the user and generates a new anonymous id. Call on logout. */
    @JvmStatic
    public fun reset() {
        requireRuntime()?.reset()
    }

    /** Uploads queued events as soon as the device is online, without waiting for a full batch. */
    @JvmStatic
    public fun flush() {
        requireRuntime()?.flush()
    }

    internal fun pipelineOrNull(): EventPipeline? = runtime?.pipeline

    private fun requireRuntime(): BeaconRuntime? {
        val current = runtime
        if (current == null) Log.w(TAG, "Call Beacon.initialize() before using the SDK")
        return current
    }

    private const val TAG = "Beacon"
}
