package com.maniramesh.beacon.internal.upload

import com.maniramesh.beacon.UploadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponseClassificationTest {

    @Test
    fun `2xx is success`() {
        assertEquals(UploadResult.Success, classifyResponse(200))
        assertEquals(UploadResult.Success, classifyResponse(202))
    }

    @Test
    fun `timeouts, rate limits and server errors are retried`() {
        listOf(408, 429, 500, 503).forEach { code ->
            assertEquals("HTTP $code", UploadResult.Retry, classifyResponse(code))
        }
    }

    @Test
    fun `auth errors are retried so a bad key doesn't wipe the queue`() {
        listOf(401, 403).forEach { code ->
            assertEquals("HTTP $code", UploadResult.Retry, classifyResponse(code))
        }
    }

    @Test
    fun `other client errors reject the batch`() {
        listOf(400, 404, 413, 422).forEach { code ->
            assertTrue("HTTP $code", classifyResponse(code) is UploadResult.Rejected)
        }
    }
}
