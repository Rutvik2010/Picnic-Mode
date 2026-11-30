package com.picnicmode.app.qr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.picnicmode.app.crypto.PicnicCrypto
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GeneratedStudentQr(
    val payload: QrPayload,
    val bitmap: Bitmap,
)

class QrGenerator(
    private val crypto: PicnicCrypto,
) {
    fun generateSignedPayloads(
        studentNames: List<String>,
        unlockCode: String?,
        startTimeMs: Long,
        endTimeMs: Long,
        signer: PicnicCrypto.TeacherSigner,
    ): List<QrPayload> {
        val secretHash = unlockCode?.let { code ->
            val validation = crypto.validateUnlockCode(code)
            require(validation.isValid) {
                validation.errorMessage ?: "Invalid unlock code"
            }
            crypto.hashSecret(code.trim())
        }

        return studentNames.mapIndexed { index, rawName ->
            val name = rawName.trim().ifEmpty { "Student ${index + 1}" }
            val studentId = "STU-${(index + 1).toString().padStart(3, '0')}"
            val nonce = crypto.generateNonce()
            val iterCount = secretHash?.iterations ?: PicnicCrypto.DEFAULT_ITERATIONS
            val signData = PicnicCrypto.ActivationSignData(
                studentId = studentId,
                name = name,
                startTime = startTimeMs,
                endTime = endTimeMs,
                nonce = nonce,
                unlockHash = secretHash?.hashBase64,
                unlockSalt = secretHash?.saltBase64,
                iterations = iterCount,
            )
            val signature = crypto.signActivation(signData, signer)
            QrPayload(
                studentId = studentId,
                name = name,
                startTime = startTimeMs,
                endTime = endTimeMs,
                nonce = nonce,
                unlockCodeHash = secretHash?.hashBase64,
                unlockCodeSalt = secretHash?.saltBase64,
                iterations = iterCount,
                signature = signature,
            )
        }
    }

    fun signChallenge(
        challenge: ChallengeQr,
        signer: PicnicCrypto.TeacherSigner,
    ): ChallengeResponseQr {
        val sig = crypto.signChallenge(
            sessionId = challenge.sessionId,
            challengeBase64 = challenge.challenge,
            createdAtMs = challenge.createdAt,
            signer = signer,
        )
        return ChallengeResponseQr(
            sessionId = challenge.sessionId,
            challenge = challenge.challenge,
            createdAt = challenge.createdAt,
            signature = sig,
        )
    }

    fun renderQrBitmap(
        content: String,
        sizePx: Int = 512,
    ): Bitmap {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2,
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
    }

    fun exportQrToPng(
        context: Context,
        item: GeneratedStudentQr,
    ): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = item.payload.studentId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "snapshot_qr_$safeName.png")

        val width = 600
        val height = 700
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }

        canvas.drawText("Snapshot Pass", width / 2f, 48f, titlePaint)
        canvas.drawText("${item.payload.name} (${item.payload.studentId})", width / 2f, 84f, subPaint)

        val qrScaled = Bitmap.createScaledBitmap(item.bitmap, 500, 500, false)
        canvas.drawBitmap(qrScaled, 50f, 108f, null)

        val dateFmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        canvas.drawText(
            "Valid until ${dateFmt.format(Date(item.payload.endTime))}",
            width / 2f,
            655f,
            subPaint,
        )

        FileOutputStream(file).use { fos ->
            out.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        return file
    }

    fun exportQrsToPdf(
        context: Context,
        items: List<GeneratedStudentQr>,
    ): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "snapshot_passes_${System.currentTimeMillis()}.pdf")

        val pdf = PdfDocument()
        val pageWidth = 595 // A4 at 72 dpi
        val pageHeight = 842
        val dateFmt = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault())

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 13f
            textAlign = Paint.Align.CENTER
        }

        items.chunked(2).forEachIndexed { pageIndex, pair ->
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            pair.forEachIndexed { slotIndex, item ->
                val topOffset = if (slotIndex == 0) 40f else 430f
                canvas.drawText("Snapshot Student Pass", pageWidth / 2f, topOffset + 20f, titlePaint)
                canvas.drawText(
                    "${item.payload.name}  •  ${item.payload.studentId}",
                    pageWidth / 2f,
                    topOffset + 45f,
                    bodyPaint,
                )
                val qrSize = 260
                val qrScaled = Bitmap.createScaledBitmap(item.bitmap, qrSize, qrSize, false)
                canvas.drawBitmap(qrScaled, (pageWidth - qrSize) / 2f, topOffset + 60f, null)
                canvas.drawText(
                    "Ends: ${dateFmt.format(Date(item.payload.endTime))}",
                    pageWidth / 2f,
                    topOffset + 345f,
                    bodyPaint,
                )
            }
            pdf.finishPage(page)
        }

        FileOutputStream(file).use { fos ->
            pdf.writeTo(fos)
        }
        pdf.close()
        return file
    }
}
