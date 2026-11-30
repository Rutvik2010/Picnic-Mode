package com.picnicmode.app.qr

import com.picnicmode.app.crypto.PicnicCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrPayloadTest {
    @Test
    fun `valid payload round trips through JSON and never contains plain unlock code`() {
        val crypto = PicnicCrypto()
        val plainUnlockCode = "amber-falcon-river-stone"
        val hash = crypto.hashSecret(plainUnlockCode)
        val payload = QrPayload(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1000L,
            endTime = 5000L,
            nonce = "abc123",
            unlockCodeHash = hash.hashBase64,
            unlockCodeSalt = hash.saltBase64,
            signature = "c2ln",
        )
        val json = payload.toJson()
        assertFalse("Plain unlock code must never appear in QR JSON", json.contains(plainUnlockCode))
        val decoded = QrPayload.fromJson(json)
        assertNotNull(decoded)
        assertEquals(payload, decoded)
    }

    @Test
    fun `mode B payload with null unlockCodeHash round trips`() {
        val payload = QrPayload(
            studentId = "STU-002",
            name = "Bob",
            startTime = 1000L,
            endTime = 5000L,
            nonce = "xyz789",
            unlockCodeHash = null,
            unlockCodeSalt = null,
            signature = "c2ln",
        )
        val decoded = QrPayload.fromJson(payload.toJson())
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
            unlockCodeHash = null,
            unlockCodeSalt = null,
            signature = "c2ln",
        )
        assertNull(QrPayload.fromJson(badTime.toJson()))
    }
}
