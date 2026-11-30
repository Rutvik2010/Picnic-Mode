package com.picnicmode.app.session

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.picnicmode.app.BuildConfig
import com.picnicmode.app.crypto.PicnicCrypto
import com.picnicmode.app.data.ActiveSessionState
import com.picnicmode.app.data.PicnicDao
import com.picnicmode.app.data.PicnicPreferences
import com.picnicmode.app.data.SessionReportEntity
import com.picnicmode.app.data.UsedNonceEntity
import com.picnicmode.app.lock.LockController
import com.picnicmode.app.lock.PackageResolver
import com.picnicmode.app.lock.PicnicForegroundService
import com.picnicmode.app.qr.ChallengeQr
import com.picnicmode.app.qr.ChallengeResponseQr
import com.picnicmode.app.qr.QrPayload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

sealed interface ActivationResult {
    data class Success(val session: ActiveSessionState) : ActivationResult
    data class Error(val message: String) : ActivationResult
}

sealed interface UnlockResult {
    data class Success(val report: SessionReportEntity) : UnlockResult
    data class WrongCode(
        val remainingAttemptsBeforeLockout: Int,
        val lockoutDurationMs: Long,
    ) : UnlockResult
    data class LockedOut(val remainingLockoutMs: Long) : UnlockResult
    data class Error(val message: String) : UnlockResult
}

sealed interface PinKeyResult {
    data class Success(val publicKeyBase64: String) : PinKeyResult
    data class Error(val message: String) : PinKeyResult
}

class SessionManager(
    private val context: Context,
    private val crypto: PicnicCrypto,
    private val prefs: PicnicPreferences,
    private val dao: PicnicDao,
    private val packageResolver: PackageResolver,
    private val lockController: LockController,
) {
    private val sessionMutex = Mutex()

    private val _recentFinishedReport = MutableStateFlow<SessionReportEntity?>(null)
    val recentFinishedReport: StateFlow<SessionReportEntity?> = _recentFinishedReport.asStateFlow()

    fun dismissRecentReport() {
        _recentFinishedReport.value = null
    }

    val activeSession: Flow<ActiveSessionState> = prefs.activeSession
    val pinnedTeacherPublicKey: Flow<String?> = prefs.pinnedTeacherPublicKey
    val reports: Flow<List<SessionReportEntity>> = dao.observeReports()
    val latestReport: Flow<SessionReportEntity?> = dao.observeLatestReport()

    suspend fun resolveTrustedPublicKey(
        isDebug: Boolean = BuildConfig.DEBUG,
        pinnedBuildKey: String = BuildConfig.PINNED_TEACHER_KEY,
    ): String? {
        if (!isDebug) {
            return pinnedBuildKey.trim().takeIf { it.isNotEmpty() }
        }
        return prefs.getPinnedTeacherPublicKey()?.trim()?.takeIf { it.isNotEmpty() }
            ?: pinnedBuildKey.trim().takeIf { it.isNotEmpty() }
    }

    suspend fun pinTeacherPublicKey(
        publicKeyBase64: String,
        isDebug: Boolean = BuildConfig.DEBUG,
    ): PinKeyResult {
        if (!isDebug) {
            return PinKeyResult.Error("Key pinning is locked to BuildConfig.PINNED_TEACHER_KEY in release builds.")
        }
        if (prefs.activeSession.first().isActive) {
            return PinKeyResult.Error("Cannot change pinned public key during an active session.")
        }
        val trimmed = publicKeyBase64.trim()
        if (trimmed.isBlank()) {
            return PinKeyResult.Error("Public key is empty.")
        }
        prefs.setPinnedTeacherPublicKey(trimmed)
        return PinKeyResult.Success(trimmed)
    }

    suspend fun verifyAndActivateQr(
        rawQrJson: String,
        selectedMusicPackage: String?,
        activity: Activity? = null,
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ): ActivationResult = sessionMutex.withLock {
        val pinnedPubKey = resolveTrustedPublicKey()
            ?: return ActivationResult.Error("No pinned Teacher Public Key configured.")

        val payload = QrPayload.fromJson(rawQrJson)
            ?: return ActivationResult.Error("Invalid QR code format.")

        val validSignature = crypto.verifyActivationSignature(
            input = payload.toSignData(),
            signatureBase64 = payload.signature,
            publicKeyBase64 = pinnedPubKey,
        )
        if (!validSignature) {
            return ActivationResult.Error("Forged or tampered QR code (signature mismatch).")
        }

        if (payload.endTime <= nowWallMs) {
            return ActivationResult.Error("This QR pass has already expired.")
        }

        if (dao.isNonceUsed(payload.nonce)) {
            return ActivationResult.Error("This QR pass has already been used.")
        }

        dao.insertNonce(
            UsedNonceEntity(
                nonce = payload.nonce,
                studentId = payload.studentId,
                usedAtWallMs = nowWallMs,
            ),
        )

        if (payload.unlockCodeHash != null && payload.unlockCodeSalt != null) {
            prefs.setSchoolCodeHash(
                PicnicCrypto.SecretHash(
                    hashBase64 = payload.unlockCodeHash,
                    saltBase64 = payload.unlockCodeSalt,
                    iterations = payload.iterations,
                ),
            )
        } else {
            // Mode B (challenge-response only): store no unlock code hash
            prefs.setSchoolCodeHash(null)
        }

        if (!selectedMusicPackage.isNullOrBlank()) {
            prefs.setSelectedMusicPackage(selectedMusicPackage)
        }

        val sessionId = UUID.randomUUID().toString()
        prefs.startSession(
            sessionId = sessionId,
            studentId = payload.studentId,
            studentName = payload.name,
            startWallMs = nowWallMs,
            endWallMs = payload.endTime,
            startElapsedMs = nowElapsedMs,
        )

        startLockAndService(activity, selectedMusicPackage)

        val session = prefs.activeSession.first()
        ActivationResult.Success(session)
    }

    suspend fun attemptUnlock(
        enteredUnlockCode: String,
        activity: Activity? = null,
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ): UnlockResult = sessionMutex.withLock {
        val state = prefs.activeSession.first()
        if (!state.isActive) {
            return UnlockResult.Error("No active Snapshot session.")
        }

        val lockoutSync = SessionPolicy.syncLockoutAcrossReboot(
            lockoutUntilElapsedMs = state.lockoutUntilElapsedMs,
            storedLockoutRemainingMs = state.lockoutRemainingMs,
            lastKnownElapsedMs = state.lastKnownElapsedMs,
            currentElapsedMs = nowElapsedMs,
        )
        if (SessionPolicy.isLockedOut(lockoutSync.lockoutUntilElapsedMs, nowElapsedMs)) {
            val remaining = SessionPolicy.remainingLockoutMs(lockoutSync.lockoutUntilElapsedMs, nowElapsedMs)
            return UnlockResult.LockedOut(remaining)
        }

        val storedHash = prefs.getSchoolCodeHash()
            ?: return UnlockResult.Error("This session uses Teacher Challenge-Response unlock.")

        val valid = crypto.verifySecret(enteredUnlockCode.trim(), storedHash)
        if (!valid) {
            val attemptResult = SessionPolicy.evaluateWrongUnlockAttempt(
                currentFailedAttempts = state.failedUnlockAttempts,
                currentLockoutLevel = state.lockoutLevel,
                currentElapsedMs = nowElapsedMs,
            )
            prefs.updateUnlockAttempts(
                failedAttempts = attemptResult.failedAttempts,
                lockoutUntilElapsedMs = attemptResult.lockoutUntilElapsedMs,
                lockoutRemainingMs = attemptResult.lockoutRemainingMs,
                lockoutLevel = attemptResult.lockoutLevel,
            )
            return UnlockResult.WrongCode(
                remainingAttemptsBeforeLockout = if (attemptResult.triggeredLockout) {
                    0
                } else {
                    SessionPolicy.MAX_ATTEMPTS_BEFORE_LOCKOUT - attemptResult.failedAttempts
                },
                lockoutDurationMs = attemptResult.lockoutDurationMs,
            )
        }

        val report = finishSessionLocked(
            state = state,
            unlockReason = "Unlock code entered",
            activity = activity,
            nowWallMs = nowWallMs,
            nowElapsedMs = nowElapsedMs,
        )
        UnlockResult.Success(report)
    }

    suspend fun createUnlockChallenge(
        nowWallMs: Long = System.currentTimeMillis(),
    ): ChallengeQr? = sessionMutex.withLock {
        val state = prefs.activeSession.first()
        if (!state.isActive || state.sessionId.isBlank()) return null
        val challenge = crypto.generateRandomBytesBase64(16)
        prefs.setPendingChallenge(challenge, nowWallMs)
        ChallengeQr(
            sessionId = state.sessionId,
            challenge = challenge,
            createdAt = nowWallMs,
        )
    }

    suspend fun verifyChallengeResponseAndUnlock(
        rawResponseJson: String,
        activity: Activity? = null,
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ): UnlockResult = sessionMutex.withLock {
        val state = prefs.activeSession.first()
        if (!state.isActive) {
            return UnlockResult.Error("No active Snapshot session.")
        }
        val pinnedPubKey = resolveTrustedPublicKey()
            ?: return UnlockResult.Error("Pinned Teacher Public Key missing.")

        val response = ChallengeResponseQr.fromJson(rawResponseJson)
            ?: return UnlockResult.Error("Invalid challenge response QR.")

        val pending = prefs.getPendingChallenge()
            ?: return UnlockResult.Error("No active challenge. Generate a new challenge QR.")

        val challengeNonceKey = "chal:${response.challenge}"
        if (dao.isNonceUsed(challengeNonceKey)) {
            return UnlockResult.Error("This challenge response was already used (replay rejected).")
        }

        if (response.sessionId != state.sessionId ||
            response.challenge != pending.first ||
            response.createdAt != pending.second
        ) {
            return UnlockResult.Error("Challenge mismatch or expired challenge.")
        }

        val sigOk = crypto.verifyChallengeSignature(
            sessionId = response.sessionId,
            challengeBase64 = response.challenge,
            createdAtMs = response.createdAt,
            signatureBase64 = response.signature,
            publicKeyBase64 = pinnedPubKey,
        )
        if (!sigOk) {
            return UnlockResult.Error("Invalid Teacher signature on challenge response.")
        }

        dao.insertNonce(
            UsedNonceEntity(
                nonce = challengeNonceKey,
                studentId = state.studentId,
                usedAtWallMs = nowWallMs,
            ),
        )
        prefs.clearPendingChallenge()

        val report = finishSessionLocked(
            state = state,
            unlockReason = "Teacher challenge-response",
            activity = activity,
            nowWallMs = nowWallMs,
            nowElapsedMs = nowElapsedMs,
        )
        UnlockResult.Success(report)
    }

    suspend fun tickAndAutoUnlockIfNeeded(
        activity: Activity? = null,
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ): SessionPolicy.ClockEvalResult? = sessionMutex.withLock {
        val state = prefs.activeSession.first()
        if (!state.isActive) return null

        val eval = SessionPolicy.evaluateClockAndRemaining(
            startWallMs = state.startWallMs,
            endWallMs = state.endWallMs,
            accumulatedElapsedMs = state.accumulatedElapsedMs,
            lastKnownWallMs = state.lastKnownWallMs,
            lastKnownElapsedMs = state.lastKnownElapsedMs,
            alreadyTampered = state.clockTamperDetected,
            currentWallMs = nowWallMs,
            currentElapsedMs = nowElapsedMs,
        )

        val lockoutSync = SessionPolicy.syncLockoutAcrossReboot(
            lockoutUntilElapsedMs = state.lockoutUntilElapsedMs,
            storedLockoutRemainingMs = state.lockoutRemainingMs,
            lastKnownElapsedMs = state.lastKnownElapsedMs,
            currentElapsedMs = nowElapsedMs,
        )

        if (eval.tamperDetectedThisTick) {
            prefs.recordClockTamper()
        }
        prefs.updateClockAnchor(
            wallMs = nowWallMs,
            elapsedMs = nowElapsedMs,
            accumulatedElapsedMs = eval.newAccumulatedElapsedMs,
            lockoutUntilElapsedMs = lockoutSync.lockoutUntilElapsedMs,
            lockoutRemainingMs = lockoutSync.lockoutRemainingMs,
        )

        if (eval.isExpired) {
            val latestState = prefs.activeSession.first()
            finishSessionLocked(
                state = latestState,
                unlockReason = "Session timer expired",
                activity = activity,
                nowWallMs = nowWallMs,
                nowElapsedMs = nowElapsedMs,
            )
        }
        eval
    }

    suspend fun recordWatchdogBounce() {
        prefs.incrementWatchdogBounce()
    }

    suspend fun getAllowedPackages(): Set<String> {
        val musicPkg = prefs.selectedMusicPackage.first()
        return packageResolver.buildAllowedPackages(musicPkg)
    }

    fun startLockAndService(
        activity: Activity?,
        selectedMusicPackage: String?,
    ) {
        val intent = Intent(context, PicnicForegroundService::class.java).apply {
            action = PicnicForegroundService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(context, intent)
        } else {
            context.startService(intent)
        }
        lockController.applyLockLayers(activity, selectedMusicPackage)
    }

    private suspend fun finishSessionLocked(
        state: ActiveSessionState,
        unlockReason: String,
        activity: Activity?,
        nowWallMs: Long,
        nowElapsedMs: Long,
    ): SessionReportEntity {
        val durationMs = state.accumulatedElapsedMs.coerceAtLeast(0L)
        val photosCount = countPhotosTakenDuringSession(state.startWallMs, nowWallMs)

        val report = SessionReportEntity(
            studentId = state.studentId,
            studentName = state.studentName,
            startTimeMs = state.startWallMs,
            endTimeMs = state.endWallMs,
            actualUnlockTimeMs = nowWallMs,
            durationMs = durationMs,
            watchdogBounceCount = state.watchdogBounceCount,
            photosTakenCount = photosCount,
            clockTamperCount = state.clockTamperCount,
            unlockReason = unlockReason,
        )
        val id = dao.insertReport(report)
        prefs.clearSession()

        lockController.releaseLockLayers(activity)
        val stopIntent = Intent(context, PicnicForegroundService::class.java).apply {
            action = PicnicForegroundService.ACTION_STOP
        }
        context.startService(stopIntent)

        val saved = report.copy(id = id)
        _recentFinishedReport.value = saved
        return saved
    }

    private fun countPhotosTakenDuringSession(
        startWallMs: Long,
        endWallMs: Long,
    ): Int {
        return try {
            val startSec = startWallMs / 1000L
            val endSec = (endWallMs / 1000L) + 1L
            val projection = arrayOf(MediaStore.Images.Media._ID)
            val selection = "${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.DATE_ADDED} <= ?"
            val args = arrayOf(startSec.toString(), endSec.toString())
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null,
            )?.use { cursor ->
                cursor.count
            } ?: 0
        } catch (_: SecurityException) {
            0
        } catch (_: Exception) {
            0
        }
    }
}
