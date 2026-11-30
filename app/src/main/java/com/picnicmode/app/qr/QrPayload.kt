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
    val salt: String,
    val signature: String,
) {
    fun toSignInput(): PicnicCrypto.QrSignInput = PicnicCrypto.QrSignInput(
        studentId = studentId,
        name = name,
        startTime = startTime,
        endTime = endTime,
        nonce = nonce,
        salt = salt,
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
                if (parsed.studentId.isBlank() ||
                    parsed.name.isBlank() ||
                    parsed.nonce.isBlank() ||
                    parsed.salt.isBlank() ||
                    parsed.signature.isBlank() ||
                    parsed.endTime <= parsed.startTime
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
