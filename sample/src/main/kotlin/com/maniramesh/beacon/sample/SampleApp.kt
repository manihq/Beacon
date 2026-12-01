package com.maniramesh.beacon.sample

import android.app.Application
import android.util.Log
import com.maniramesh.beacon.Beacon
import com.maniramesh.beacon.BeaconConfig
import com.maniramesh.beacon.EventUploader
import com.maniramesh.beacon.UploadResult
import kotlinx.coroutines.delay

class SampleApp : Application() {

    override fun onCreate() {
        super.onCreate()

        // The sample has no backend, so batches are printed to Logcat instead.
        // In a real app you'd pass your collector URL to Builder() instead.
        val logcatUploader = EventUploader { events ->
            delay(300) // pretend to be a network call
            events.forEach { Log.i("BeaconSample", it.json) }
            Log.i("BeaconSample", "Uploaded a batch of ${events.size}")
            UploadResult.Success
        }

        Beacon.initialize(
            this,
            BeaconConfig.Builder()
                .uploader(logcatUploader)
                .batchSize(5)
                .flushInterval(15_000)
                .logLevel(BeaconConfig.LogLevel.Debug)
                .build(),
        )

        // Sent with every event. Super properties are in-memory, so set them on each launch.
        Beacon.register(mapOf("app_flavor" to "sample"))
    }
}
