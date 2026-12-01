package com.maniramesh.beacon

import org.junit.Assert.assertEquals
import org.junit.Test

class BeaconConfigTest {

    @Test
    fun `builder applies defaults`() {
        val config = BeaconConfig.Builder("https://example.com/batch").build()

        assertEquals(20, config.batchSize)
        assertEquals(30_000L, config.flushIntervalMillis)
        assertEquals(1_000, config.maxQueueSize)
    }

    @Test
    fun `a custom uploader replaces the endpoint`() {
        val uploader = EventUploader { UploadResult.Success }
        val config = BeaconConfig.Builder().uploader(uploader).build()

        assertEquals(uploader, config.uploader)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `needs an endpoint or an uploader`() {
        BeaconConfig.Builder().build()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `queue must hold at least one batch`() {
        BeaconConfig.Builder("https://example.com").batchSize(50).maxQueueSize(10).build()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects an endpoint that isn't a URL`() {
        BeaconConfig.Builder("collect.example.com/batch").build()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects a non-http endpoint`() {
        BeaconConfig.Builder("ftp://example.com/batch").build()
    }

    @Test
    fun `accepts http and https endpoints`() {
        BeaconConfig.Builder("https://example.com/batch").build()
        BeaconConfig.Builder("http://10.0.2.2:8080/batch").build()
    }
}
