package com.picnicmode.app.qr

import com.picnicmode.app.crypto.PicnicCrypto
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class QrPayload(
    val studentId: String,
    val name: String,
    val startTime: Long,
    val endTime: Long,
    val nonce: String,
    val unlockCodeHash: String? = null,
    val unlockCodeSalt: String? = null,
    val iterations: Int = PicnicCrypto.DEFAULT_ITERATIONS,
    val signature: String,
) {
    fun toSignData(): PicnicCrypto.ActivationSignData = PicnicCrypto.ActivationSignData(
        studentId = studentId,
        name = name,
        startTime = startTime,
        endTime = endTime,
        nonce = nonce,
        unlockHash = unlockCodeHash,
        unlockSalt = unlockCodeSalt,
        iterations = iterations,
    )

    fun toJson(): String = json.encodeToString(this)

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(raw: String): QrPayload? {
            return try {
                val parsed = json.decodeFromString<QrPayload>(raw.trim())
                val hashPairValid = (parsed.unlockCodeHash == null && parsed.unlockCodeSalt == null) ||
                    (!parsed.unlockCodeHash.isNullOrBlank() && !parsed.unlockCodeSalt.isNullOrBlank())
                if (parsed.studentId.isBlank() ||
                    parsed.name.isBlank() ||
                    parsed.nonce.isBlank() ||
                    parsed.signature.isBlank() ||
                    parsed.endTime <= parsed.startTime ||
                    parsed.iterations < PicnicCrypto.MIN_ITERATIONS ||
                    !hashPairValid
                ) {
                    null
                } else {
                    parsed
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

@Serializable
data class TeacherPublicKeyQr(
    val type: String = TYPE,
    val publicKeyBase64: String,
) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        const val TYPE = "SNAPSHOT_TEACHER_KEY"
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(raw: String): TeacherPublicKeyQr? {
            return try {
                val parsed = json.decodeFromString<TeacherPublicKeyQr>(raw.trim())
                if (parsed.type == TYPE && parsed.publicKeyBase64.isNotBlank()) parsed else null
            } catch (_: Exception) {
                null
            }
        }
    }
}

@Serializable
data class ChallengeQr(
    val type: String = TYPE,
    val sessionId: String,
    val challenge: String,
    val createdAt: Long,
) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        const val TYPE = "SNAPSHOT_CHALLENGE"
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(raw: String): ChallengeQr? {
            return try {
                val parsed = json.decodeFromString<ChallengeQr>(raw.trim())
                if (parsed.type == TYPE &&
                    parsed.sessionId.isNotBlank() &&
                    parsed.challenge.isNotBlank() &&
                    parsed.createdAt > 0L
                ) {
                    parsed
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

@Serializable
data class ChallengeResponseQr(
    val type: String = TYPE,
    val sessionId: String,
    val challenge: String,
    val createdAt: Long,
    val signature: String,
) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        const val TYPE = "SNAPSHOT_CHALLENGE_RESPONSE"
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(raw: String): ChallengeResponseQr? {
            return try {
                val parsed = json.decodeFromString<ChallengeResponseQr>(raw.trim())
                if (parsed.type == TYPE &&
                    parsed.sessionId.isNotBlank() &&
                    parsed.challenge.isNotBlank() &&
                    parsed.signature.isNotBlank() &&
                    parsed.createdAt > 0L
                ) {
                    parsed
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
