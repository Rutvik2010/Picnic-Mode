package com.picnicmode.app.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives for Picnic Mode:
 * - PBKDF2-HMAC-SHA256 key derivation and password/PIN hashing (100,000+ iterations)
 * - HMAC-SHA256 signing and constant-time verification for student QR payloads
 */
class PicnicCrypto(
    private val iterations: Int = DEFAULT_ITERATIONS,
) {
    init {
        require(iterations >= MIN_ITERATIONS) {
            "PBKDF2 iterations must be at least $MIN_ITERATIONS"
        }
    }

    data class SecretHash(
        val hashBase64: String,
        val saltBase64: String,
        val iterations: Int,
    )

    data class QrSignInput(
        val studentId: String,
        val name: String,
        val startTime: Long,
        val endTime: Long,
        val nonce: String,
        val salt: String,
    )

    fun generateSalt(numBytes: Int = SALT_BYTES): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun generateNonce(numBytes: Int = NONCE_BYTES): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun hashSecret(
        secret: String,
        saltBase64: String = generateSalt(),
    ): SecretHash {
        val derived = deriveKey(secret, saltBase64, iterations)
        return SecretHash(
            hashBase64 = Base64.getEncoder().encodeToString(derived),
            saltBase64 = saltBase64,
            iterations = iterations,
        )
    }

    fun verifySecret(
        secret: String,
        stored: SecretHash,
    ): Boolean {
        if (secret.isEmpty() || stored.hashBase64.isEmpty() || stored.saltBase64.isEmpty()) {
            return false
        }
        return try {
            val expected = Base64.getDecoder().decode(stored.hashBase64)
            val actual = deriveKey(secret, stored.saltBase64, stored.iterations)
            MessageDigest.isEqual(expected, actual)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    fun signQrPayload(
        input: QrSignInput,
        schoolCode: String,
    ): String {
        require(schoolCode.isNotBlank()) { "School code must not be blank" }
        val key = deriveKey(schoolCode, input.salt, iterations)
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key, HMAC_ALGORITHM))
        val canonical = canonicalString(input)
        val hmacBytes = mac.doFinal(canonical.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(hmacBytes)
    }

    fun verifyQrSignature(
        input: QrSignInput,
        signatureBase64: String,
        schoolCode: String,
    ): Boolean {
        if (schoolCode.isBlank() || signatureBase64.isBlank() || input.salt.isBlank()) {
            return false
        }
        return try {
            val expectedSig = Base64.getDecoder().decode(signatureBase64)
            val actualSigBase64 = signQrPayload(input, schoolCode)
            val actualSig = Base64.getDecoder().decode(actualSigBase64)
            MessageDigest.isEqual(expectedSig, actualSig)
        } catch (_: Exception) {
            false
        }
    }

    private fun deriveKey(
        secret: String,
        saltBase64: String,
        iterCount: Int,
    ): ByteArray {
        val salt = Base64.getDecoder().decode(saltBase64)
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterCount, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun canonicalString(input: QrSignInput): String {
        // Length-prefix or unambiguous delimiter? Escaping '|' prevents delimiter injection.
        fun esc(s: String) = s.replace("\\", "\\\\").replace("|", "\\|")
        return listOf(
            esc(input.studentId),
            esc(input.name),
            input.startTime.toString(),
            input.endTime.toString(),
            esc(input.nonce),
            esc(input.salt),
        ).joinToString("|")
    }

    companion object {
        const val MIN_ITERATIONS = 100_000
        const val DEFAULT_ITERATIONS = 100_000
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_BYTES = 16
        private const val NONCE_BYTES = 16
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val HMAC_ALGORITHM = "HmacSHA256"
        private val secureRandom = SecureRandom()
    }
}
