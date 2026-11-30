package com.picnicmode.app.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrPayloadTest {
    @Test
    fun `valid payload round trips through JSON`() {
        val payload = QrPayload(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1000L,
            endTime = 5000L,
            nonce = "abc123",
            salt = "c2FsdA==",
            signature = "c2ln",
        )
        val decoded = QrPayload.fromJson(payload.toJson())
        assertNotNull(decoded)
        assertEquals(payload, decoded)
    }

    @Test
    fun `rejects invalid JSON and invalid time range`() {
        assertNull(QrPayload.fromJson("not json"))
        val badTime = QrPayload(
            studentId = "STU-001",
            name = "Alice",
            startTime = 5000L,
            endTime = 1000L,
            nonce = "abc",
            salt = "c2FsdA==",
            signature = "c2ln",
        )
        assertNull(QrPayload.fromJson(badTime.toJson()))
    }
}
