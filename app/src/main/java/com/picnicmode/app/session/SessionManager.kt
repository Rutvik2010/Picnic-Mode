package com.picnicmode.app.session

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.picnicmode.app.crypto.PicnicCrypto
import com.picnicmode.app.data.ActiveSessionState
import com.picnicmode.app.data.PicnicDao
import com.picnicmode.app.data.PicnicPreferences
import com.picnicmode.app.data.SessionReportEntity
import com.picnicmode.app.data.UsedNonceEntity
import com.picnicmode.app.lock.LockController
import com.picnicmode.app.lock.PackageResolver
import com.picnicmode.app.lock.PicnicForegroundService
import com.picnicmode.app.qr.QrPayload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    val reports: Flow<List<SessionReportEntity>> = dao.observeReports()
    val latestReport: Flow<SessionReportEntity?> = dao.observeLatestReport()

    suspend fun verifyAndActivateQr(
        rawQrJson: String,
        schoolCode: String,
        selectedMusicPackage: String?,
        activity: Activity? = null,
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ): ActivationResult = sessionMutex.withLock {
        val trimmedCode = schoolCode.trim()
        if (trimmedCode.isEmpty()) {
            return ActivationResult.Error("Please enter the school unlock code.")
        }

        val payload = QrPayload.fromJson(rawQrJson)
            ?: return ActivationResult.Error("Invalid QR code format.")

        val validSignature = crypto.verifyQrSignature(
            input = payload.toSignInput(),
            signatureBase64 = payload.signature,
            schoolCode = trimmedCode,
        )
        if (!validSignature) {
            return ActivationResult.Error("Invalid school code or tampered QR code.")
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

        val codeHash = crypto.hashSecret(trimmedCode)
        prefs.setSchoolCodeHash(codeHash)
        if (!selectedMusicPackage.isNullOrBlank()) {
            prefs.setSelectedMusicPackage(selectedMusicPackage)
        }

        prefs.startSession(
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
        enteredSchoolCode: String,
        activity: Activity? = null,
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ): UnlockResult = sessionMutex.withLock {
        val state = prefs.activeSession.first()
        if (!state.isActive) {
            return UnlockResult.Error("No active Picnic Mode session.")
        }

        if (SessionPolicy.isLockedOut(state.lockoutUntilElapsedMs, nowElapsedMs)) {
            val remaining = SessionPolicy.remainingLockoutMs(state.lockoutUntilElapsedMs, nowElapsedMs)
            return UnlockResult.LockedOut(remaining)
        }

        val storedHash = prefs.getSchoolCodeHash()
            ?: return UnlockResult.Error("Stored school code hash missing.")

        val valid = crypto.verifySecret(enteredSchoolCode.trim(), storedHash)
        if (!valid) {
            val attemptResult = SessionPolicy.evaluateWrongUnlockAttempt(
                currentFailedAttempts = state.failedUnlockAttempts,
                currentLockoutLevel = state.lockoutLevel,
                currentElapsedMs = nowElapsedMs,
            )
            prefs.updateUnlockAttempts(
                failedAttempts = attemptResult.failedAttempts,
                lockoutUntilElapsedMs = attemptResult.lockoutUntilElapsedMs,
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
            unlockReason = "School code entered",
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
            startElapsedMs = state.startElapsedMs,
            lastKnownWallMs = state.lastKnownWallMs,
            lastKnownElapsedMs = state.lastKnownElapsedMs,
            alreadyTampered = state.clockTamperDetected,
            currentWallMs = nowWallMs,
            currentElapsedMs = nowElapsedMs,
        )

        if (eval.tamperDetectedThisTick) {
            prefs.recordClockTamper()
        }
        prefs.updateClockAnchor(nowWallMs, nowElapsedMs)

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
        val durationMs = (nowElapsedMs - state.startElapsedMs).coerceAtLeast(0L)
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
