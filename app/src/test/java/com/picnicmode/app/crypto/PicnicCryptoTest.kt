package com.picnicmode.app.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PicnicCryptoTest {
    private val crypto = PicnicCrypto()
    private val signer = PicnicCrypto.InMemoryTeacherSigner()

    @Test(expected = IllegalArgumentException::class)
    fun `rejects fewer than 600k iterations`() {
        PicnicCrypto(iterations = 599_999)
    }

    @Test
    fun `ECDSA sign and verify activation succeeds with pinned public key`() {
        val hash = crypto.hashSecret("maple-river-cloud-stone")
        val data = PicnicCrypto.ActivationSignData(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1_700_000_000_000L,
            endTime = 1_700_014_400_000L,
            nonce = crypto.generateNonce(),
            unlockHash = hash.hashBase64,
            unlockSalt = hash.saltBase64,
        )
        val sig = crypto.signActivation(data, signer)
        assertTrue(crypto.verifyActivationSignature(data, sig, signer.publicKeyBase64()))
    }

    @Test
    fun `forged QR signed by different key fails verification`() {
        val attackerSigner = PicnicCrypto.InMemoryTeacherSigner()
        val data = PicnicCrypto.ActivationSignData(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1_700_000_000_000L,
            endTime = 1_700_014_400_000L,
            nonce = crypto.generateNonce(),
            unlockHash = null,
            unlockSalt = null,
        )
        val forgedSig = crypto.signActivation(data, attackerSigner)
        assertFalse(crypto.verifyActivationSignature(data, forgedSig, signer.publicKeyBase64()))
    }

    @Test
    fun `tampered activation payload fails ECDSA verification`() {
        val data = PicnicCrypto.ActivationSignData(
            studentId = "STU-001",
            name = "Alice",
            startTime = 1_700_000_000_000L,
            endTime = 1_700_014_400_000L,
            nonce = crypto.generateNonce(),
            unlockHash = null,
            unlockSalt = null,
        )
        val sig = crypto.signActivation(data, signer)
        val pub = signer.publicKeyBase64()

        assertFalse(crypto.verifyActivationSignature(data.copy(studentId = "STU-002"), sig, pub))
        assertFalse(crypto.verifyActivationSignature(data.copy(name = "Bob"), sig, pub))
        assertFalse(crypto.verifyActivationSignature(data.copy(endTime = data.endTime + 60_000L), sig, pub))
        assertFalse(crypto.verifyActivationSignature(data.copy(nonce = crypto.generateNonce()), sig, pub))
        assertFalse(crypto.verifyActivationSignature(data.copy(unlockHash = "tampered"), sig, pub))
        assertFalse(crypto.verifyActivationSignature(data.copy(iterations = 1000), sig, pub))
    }

    @Test
    fun `hash and verify secret uses 600k iterations and rejects wrong secret`() {
        val stored = crypto.hashSecret("maple-river-cloud-stone")
        assertEquals(600_000, stored.iterations)
        assertTrue(crypto.verifySecret("maple-river-cloud-stone", stored))
        assertFalse(crypto.verifySecret("wrong-passphrase-123", stored))
        assertFalse(crypto.verifySecret("", stored))
    }

    @Test
    fun `weak and common unlock codes are rejected and 4-char non-common or 4-word passphrase passes`() {
        assertFalse(crypto.validateUnlockCode("abc").isValid)
        assertFalse(crypto.validateUnlockCode("1234").isValid)
        assertFalse(crypto.validateUnlockCode("password").isValid)
        assertFalse(crypto.validateUnlockCode("Picnic2026").isValid)
        assertFalse(crypto.validateUnlockCode("school123").isValid)
        assertFalse(crypto.validateUnlockCode("12345678").isValid)
        assertTrue(crypto.validateUnlockCode("K9X2").isValid)

        val passphrase = crypto.generatePassphrase(4)
        assertEquals(4, passphrase.split("-").size)
        assertTrue(crypto.validateUnlockCode(passphrase).isValid)
        assertTrue(crypto.evaluateStrength(passphrase) != PicnicCrypto.StrengthLevel.WEAK)
    }

    @Test
    fun `challenge-response ECDSA sign and verify succeeds and rejects wrong session`() {
        val challenge = crypto.generateRandomBytesBase64(16)
        val createdAt = 1_700_000_000_000L
        val sig = crypto.signChallenge("sess-1", challenge, createdAt, signer)
        val pub = signer.publicKeyBase64()

        assertTrue(crypto.verifyChallengeSignature("sess-1", challenge, createdAt, sig, pub))
        assertFalse(crypto.verifyChallengeSignature("sess-2", challenge, createdAt, sig, pub))
        assertFalse(crypto.verifyChallengeSignature("sess-1", crypto.generateRandomBytesBase64(16), createdAt, sig, pub))
    }

    @Test
    fun `generated salts and nonces are unique`() {
        assertNotEquals(crypto.generateSalt(), crypto.generateSalt())
        assertNotEquals(crypto.generateNonce(), crypto.generateNonce())
    }
}
