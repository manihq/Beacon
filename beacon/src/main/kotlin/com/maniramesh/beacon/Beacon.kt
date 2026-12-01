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

    /**
     * Adds properties that are sent with every event from now on, e.g. a plan or
     * an experiment group. A property passed to [track] with the same name wins.
     *
     * Super properties live in memory only: register them again on each launch.
     */
    @JvmStatic
    public fun register(properties: Map<String, Any?>) {
        requireRuntime()?.register(properties)
    }

    /** Stops sending the super property [name]. */
    @JvmStatic
    public fun unregister(name: String) {
        requireRuntime()?.unregister(name)
    }

    /**
     * Stops all tracking and deletes any events not yet uploaded. The choice is
     * saved, so it holds across launches until [optIn] is called.
     */
    @JvmStatic
    public fun optOut() {
        requireRuntime()?.setOptedOut(true)
    }

    /** Resumes tracking after [optOut]. */
    @JvmStatic
    public fun optIn() {
        requireRuntime()?.setOptedOut(false)
    }

    /** Whether the user has opted out with [optOut]. */
    @JvmStatic
    public fun isOptedOut(): Boolean = requireRuntime()?.isOptedOut ?: false

    /**
     * Clears the user and super properties and generates a new anonymous id.
     * Call on logout. Doesn't change the opt-out choice.
     */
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
