package com.picnicmode.app.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic primitives for Snapshot:
 * - PBKDF2-HMAC-SHA256 (600,000 iterations) for unlock code hashing and verification
 * - ECDSA P-256 (SHA256withECDSA) asymmetric signing (AndroidKeyStore) & verification (pinned public key)
 * - Unlock code policy validation, strength scoring, and 4-word passphrase generation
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

    data class ActivationSignData(
        val studentId: String,
        val name: String,
        val startTime: Long,
        val endTime: Long,
        val nonce: String,
        val unlockHash: String?,
        val unlockSalt: String?,
        val iterations: Int = DEFAULT_ITERATIONS,
    )

    data class UnlockCodeValidation(
        val isValid: Boolean,
        val errorMessage: String? = null,
    )

    enum class StrengthLevel(val label: String, val score: Float) {
        WEAK("Weak", 0.25f),
        FAIR("Fair", 0.5f),
        GOOD("Good", 0.75f),
        STRONG("Strong", 1.0f),
    }

    interface TeacherSigner {
        fun sign(data: ByteArray): String
        fun publicKeyBase64(): String
    }

    class AndroidKeyStoreTeacherSigner(
        private val alias: String = DEFAULT_KEY_ALIAS,
    ) : TeacherSigner {
        override fun sign(data: ByteArray): String {
            val privateKey = getOrCreatePrivateKey()
            val sig = Signature.getInstance(ECDSA_ALGORITHM)
            sig.initSign(privateKey)
            sig.update(data)
            return Base64.getEncoder().encodeToString(sig.sign())
        }

        override fun publicKeyBase64(): String {
            getOrCreatePrivateKey()
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val cert = ks.getCertificate(alias)
                ?: error("Missing AndroidKeyStore certificate for $alias")
            return Base64.getEncoder().encodeToString(cert.publicKey.encoded)
        }

        private fun getOrCreatePrivateKey(): PrivateKey {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(alias, null) as? PrivateKey
            if (existing != null) return existing

            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            kpg.initialize(spec)
            return kpg.generateKeyPair().private
        }
    }

    class InMemoryTeacherSigner : TeacherSigner {
        private val keyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        }.generateKeyPair()

        override fun sign(data: ByteArray): String {
            val sig = Signature.getInstance(ECDSA_ALGORITHM)
            sig.initSign(keyPair.private)
            sig.update(data)
            return Base64.getEncoder().encodeToString(sig.sign())
        }

        override fun publicKeyBase64(): String =
            Base64.getEncoder().encodeToString(keyPair.public.encoded)
    }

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

    fun generateRandomBytesBase64(numBytes: Int = 16): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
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

    fun signActivation(
        input: ActivationSignData,
        signer: TeacherSigner,
    ): String {
        return signer.sign(canonicalActivationBytes(input))
    }

    fun verifyActivationSignature(
        input: ActivationSignData,
        signatureBase64: String,
        publicKeyBase64: String,
    ): Boolean {
        return verifyEcdsaSignature(
            data = canonicalActivationBytes(input),
            signatureBase64 = signatureBase64,
            publicKeyBase64 = publicKeyBase64,
        )
    }

    fun signChallenge(
        sessionId: String,
        challengeBase64: String,
        createdAtMs: Long,
        signer: TeacherSigner,
    ): String {
        return signer.sign(canonicalChallengeBytes(sessionId, challengeBase64, createdAtMs))
    }

    fun verifyChallengeSignature(
        sessionId: String,
        challengeBase64: String,
        createdAtMs: Long,
        signatureBase64: String,
        publicKeyBase64: String,
    ): Boolean {
        return verifyEcdsaSignature(
            data = canonicalChallengeBytes(sessionId, challengeBase64, createdAtMs),
            signatureBase64 = signatureBase64,
            publicKeyBase64 = publicKeyBase64,
        )
    }

    fun verifyEcdsaSignature(
        data: ByteArray,
        signatureBase64: String,
        publicKeyBase64: String,
    ): Boolean {
        if (signatureBase64.isBlank() || publicKeyBase64.isBlank()) return false
        return try {
            val pubBytes = Base64.getDecoder().decode(publicKeyBase64)
            val pubKey: PublicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(pubBytes))
            val sigBytes = Base64.getDecoder().decode(signatureBase64)
            val sig = Signature.getInstance(ECDSA_ALGORITHM)
            sig.initVerify(pubKey)
            sig.update(data)
            sig.verify(sigBytes)
        } catch (_: Exception) {
            false
        }
    }

    fun validateUnlockCode(code: String): UnlockCodeValidation {
        val trimmed = code.trim()
        if (trimmed.length < MIN_UNLOCK_CODE_LENGTH) {
            return UnlockCodeValidation(
                isValid = false,
                errorMessage = "Unlock code must be at least $MIN_UNLOCK_CODE_LENGTH characters.",
            )
        }
        val normalized = trimmed.lowercase().replace(Regex("[^a-z0-9]"), "")
        if (trimmed.lowercase() in COMMON_CODES || normalized in COMMON_CODES) {
            return UnlockCodeValidation(
                isValid = false,
                errorMessage = "That unlock code is too common. Choose a stronger code or generate a passphrase.",
            )
        }
        return UnlockCodeValidation(isValid = true)
    }

    fun evaluateStrength(code: String): StrengthLevel {
        val trimmed = code.trim()
        if (!validateUnlockCode(trimmed).isValid) return StrengthLevel.WEAK
        var points = 0
        if (trimmed.length >= 12) points++
        if (trimmed.length >= 16) points++
        if (trimmed.any { it.isUpperCase() } && trimmed.any { it.isLowerCase() }) points++
        if (trimmed.any { it.isDigit() }) points++
        if (trimmed.any { !it.isLetterOrDigit() }) points++
        return when {
            points >= 4 -> StrengthLevel.STRONG
            points >= 2 -> StrengthLevel.GOOD
            else -> StrengthLevel.FAIR
        }
    }

    fun generatePassphrase(wordCount: Int = 4): String {
        return (1..wordCount).joinToString("-") {
            PASSPHRASE_WORDS[secureRandom.nextInt(PASSPHRASE_WORDS.size)]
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

    private fun canonicalActivationBytes(input: ActivationSignData): ByteArray {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("|", "\\|")
        val canonical = listOf(
            "ACTIVATE",
            esc(input.studentId),
            esc(input.name),
            input.startTime.toString(),
            input.endTime.toString(),
            esc(input.nonce),
            esc(input.unlockHash.orEmpty()),
            esc(input.unlockSalt.orEmpty()),
            input.iterations.toString(),
        ).joinToString("|")
        return canonical.toByteArray(Charsets.UTF_8)
    }

    private fun canonicalChallengeBytes(
        sessionId: String,
        challengeBase64: String,
        createdAtMs: Long,
    ): ByteArray {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("|", "\\|")
        val canonical = listOf(
            "CHALLENGE",
            esc(sessionId),
            esc(challengeBase64),
            createdAtMs.toString(),
        ).joinToString("|")
        return canonical.toByteArray(Charsets.UTF_8)
    }

    companion object {
        const val MIN_ITERATIONS = 600_000
        const val DEFAULT_ITERATIONS = 600_000
        const val MIN_UNLOCK_CODE_LENGTH = 4
        const val DEFAULT_KEY_ALIAS = "snapshot_teacher_signing_key"
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_BYTES = 16
        private const val NONCE_BYTES = 16
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val ECDSA_ALGORITHM = "SHA256withECDSA"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private val secureRandom = SecureRandom()

        private val COMMON_CODES = setOf(
            "1234", "12345", "123456", "1234567", "12345678", "123456789", "1234567890",
            "00000000", "11111111", "password", "passw0rd", "password1", "password123",
            "picnic", "picnic2026", "picnicmode", "snapshot", "school", "school123",
            "admin", "admin123", "qwerty", "qwerty123", "letmein", "welcome",
            "unlock", "student", "teacher", "abcdefgh", "iloveyou",
        )

        private val PASSPHRASE_WORDS = listOf(
            "acorn", "amber", "anchor", "apple", "apron", "arrow", "aspen", "atlas",
            "badge", "bamboo", "banjo", "beacon", "berry", "birch", "bison", "bloom",
            "boulder", "breeze", "bridge", "brook", "cabin", "cactus", "canyon", "cedar",
            "chalk", "clover", "cloud", "cobalt", "comet", "compass", "coral", "crane",
            "creek", "crest", "cricket", "crown", "daisy", "delta", "desert", "dolphin",
            "eagle", "ember", "falcon", "ferry", "field", "finch", "flint", "forest",
            "fossil", "frost", "garden", "geyser", "glacier", "granite", "grove", "harbor",
            "hazel", "heron", "hilltop", "horizon", "island", "jasper", "juniper", "kayak",
            "kestrel", "lantern", "larch", "laurel", "lemon", "lichen", "linden", "lotus",
            "maple", "meadow", "mesa", "mineral", "monarch", "moss", "nectar", "oak",
            "oasis", "obsidian", "orchard", "osprey", "otter", "paddle", "pebble", "pelican",
            "pine", "planet", "plover", "prairie", "quartz", "raven", "redwood", "reef",
            "ridge", "river", "robin", "sage", "salmon", "sandbar", "sequoia", "shadow",
            "shale", "shore", "silver", "sparrow", "spruce", "starlight", "stone", "summit",
            "sundial", "sycamore", "thistle", "timber", "trail", "tulip", "valley", "willow",
        )
    }
}
