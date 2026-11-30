package com.picnicmode.app.crypto

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PicnicCryptoTest {
    private val crypto = PicnicCrypto()

    @Test(expected = IllegalArgumentException::class)
    fun `rejects fewer than 100k iterations`() {
        PicnicCrypto(iterations = 99_999)
    }

    @Test
    fun `sign and verify QR payload succeeds with matching school code`() {
        val salt = crypto.generateSalt()
        val nonce = crypto.generateNonce()
        val input = PicnicCrypto.QrSignInput(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1_700_000_000_000L,
            endTime = 1_700_014_400_000L,
            nonce = nonce,
            salt = salt,
        )
        val sig = crypto.signQrPayload(input, "PICNIC-2026")
        assertTrue(crypto.verifyQrSignature(input, sig, "PICNIC-2026"))
    }

    @Test
    fun `verify QR fails with wrong school code`() {
        val input = PicnicCrypto.QrSignInput(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1_700_000_000_000L,
            endTime = 1_700_014_400_000L,
            nonce = crypto.generateNonce(),
            salt = crypto.generateSalt(),
        )
        val sig = crypto.signQrPayload(input, "PICNIC-2026")
        assertFalse(crypto.verifyQrSignature(input, sig, "WRONG-CODE"))
    }

    @Test
    fun `verify QR fails when any payload field is tampered`() {
        val input = PicnicCrypto.QrSignInput(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1_700_000_000_000L,
            endTime = 1_700_014_400_000L,
            nonce = crypto.generateNonce(),
            salt = crypto.generateSalt(),
        )
        val sig = crypto.signQrPayload(input, "PICNIC-2026")

        assertFalse(crypto.verifyQrSignature(input.copy(studentId = "STU-002"), sig, "PICNIC-2026"))
        assertFalse(crypto.verifyQrSignature(input.copy(name = "Bob"), sig, "PICNIC-2026"))
        assertFalse(crypto.verifyQrSignature(input.copy(endTime = input.endTime + 60_000L), sig, "PICNIC-2026"))
        assertFalse(crypto.verifyQrSignature(input.copy(nonce = crypto.generateNonce()), sig, "PICNIC-2026"))
        assertFalse(crypto.verifyQrSignature(input.copy(salt = crypto.generateSalt()), sig, "PICNIC-2026"))
        assertFalse(crypto.verifyQrSignature(input, "AAAA" + sig.drop(4), "PICNIC-2026"))
    }

    @Test
    fun `hash and verify secret works and rejects wrong secret`() {
        val stored = crypto.hashSecret("PICNIC-2026")
        assertTrue(stored.iterations >= 100_000)
        assertTrue(crypto.verifySecret("PICNIC-2026", stored))
        assertFalse(crypto.verifySecret("picnic-2026", stored))
        assertFalse(crypto.verifySecret("", stored))
    }

    @Test
    fun `generated salts and nonces are unique`() {
        assertNotEquals(crypto.generateSalt(), crypto.generateSalt())
        assertNotEquals(crypto.generateNonce(), crypto.generateNonce())
    }
}
