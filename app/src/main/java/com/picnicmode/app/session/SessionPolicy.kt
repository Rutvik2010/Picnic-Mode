package com.picnicmode.app.session

import kotlin.math.abs

object SessionPolicy {
    const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5
    const val BASE_LOCKOUT_MS = 60_000L // 1 minute
    const val CLOCK_TOLERANCE_MS = 60_000L // 1 minute

    data class ClockEvalResult(
        val remainingMs: Long,
        val isExpired: Boolean,
        val tamperDetectedThisTick: Boolean,
        val newAccumulatedElapsedMs: Long,
        val rebootDetected: Boolean,
    )

    data class UnlockAttemptResult(
        val failedAttempts: Int,
        val lockoutUntilElapsedMs: Long,
        val lockoutRemainingMs: Long,
        val lockoutLevel: Int,
        val triggeredLockout: Boolean,
        val lockoutDurationMs: Long,
    )

    data class LockoutSyncResult(
        val lockoutUntilElapsedMs: Long,
        val lockoutRemainingMs: Long,
    )

    fun evaluateClockAndRemaining(
        startWallMs: Long,
        endWallMs: Long,
        accumulatedElapsedMs: Long,
        lastKnownWallMs: Long,
        lastKnownElapsedMs: Long,
        alreadyTampered: Boolean,
        currentWallMs: Long,
        currentElapsedMs: Long,
    ): ClockEvalResult {
        val rebootDetected = currentElapsedMs < lastKnownElapsedMs
        val deltaElapsed = if (rebootDetected) {
            currentElapsedMs.coerceAtLeast(0L)
        } else {
            (currentElapsedMs - lastKnownElapsedMs).coerceAtLeast(0L)
        }
        val newAccumulatedElapsedMs = accumulatedElapsedMs + deltaElapsed
        val expectedWallMs = lastKnownWallMs + deltaElapsed

        val tamperDetectedThisTick = if (rebootDetected) {
            // Across a reboot wall clock can advance while powered off, but moving backwards is tampering.
            currentWallMs + CLOCK_TOLERANCE_MS < lastKnownWallMs
        } else {
            // Detect both backward and forward wall-clock jumps.
            abs(currentWallMs - expectedWallMs) > CLOCK_TOLERANCE_MS
        }

        val effectiveTampered = alreadyTampered || tamperDetectedThisTick
        val totalDurationMs = (endWallMs - startWallMs).coerceAtLeast(0L)
        val remainingByElapsed = (totalDurationMs - newAccumulatedElapsedMs).coerceAtLeast(0L)
        val remainingByWall = (endWallMs - currentWallMs).coerceAtLeast(0L)

        // If clock was tampered with (forward or backward), trust monotonic accumulated elapsed time.
        val remainingMs = if (effectiveTampered) {
            remainingByElapsed
        } else {
            remainingByWall
        }

        return ClockEvalResult(
            remainingMs = remainingMs,
            isExpired = remainingMs <= 0L,
            tamperDetectedThisTick = tamperDetectedThisTick,
            newAccumulatedElapsedMs = newAccumulatedElapsedMs,
            rebootDetected = rebootDetected,
        )
    }

    fun syncLockoutAcrossReboot(
        lockoutUntilElapsedMs: Long,
        storedLockoutRemainingMs: Long,
        lastKnownElapsedMs: Long,
        currentElapsedMs: Long,
    ): LockoutSyncResult {
        val rebootDetected = currentElapsedMs < lastKnownElapsedMs
        return if (rebootDetected) {
            if (storedLockoutRemainingMs > 0L) {
                LockoutSyncResult(
                    lockoutUntilElapsedMs = currentElapsedMs + storedLockoutRemainingMs,
                    lockoutRemainingMs = storedLockoutRemainingMs,
                )
            } else {
                LockoutSyncResult(0L, 0L)
            }
        } else {
            val remaining = (lockoutUntilElapsedMs - currentElapsedMs).coerceAtLeast(0L)
            LockoutSyncResult(
                lockoutUntilElapsedMs = if (remaining > 0L) lockoutUntilElapsedMs else 0L,
                lockoutRemainingMs = remaining,
            )
        }
    }

    fun evaluateWrongUnlockAttempt(
        currentFailedAttempts: Int,
        currentLockoutLevel: Int,
        currentElapsedMs: Long,
    ): UnlockAttemptResult {
        val nextAttempts = currentFailedAttempts + 1
        return if (nextAttempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
            val shift = currentLockoutLevel.coerceIn(0, 6)
            val lockoutDurationMs = BASE_LOCKOUT_MS * (1L shl shift)
            UnlockAttemptResult(
                failedAttempts = 0,
                lockoutUntilElapsedMs = currentElapsedMs + lockoutDurationMs,
                lockoutRemainingMs = lockoutDurationMs,
                lockoutLevel = currentLockoutLevel + 1,
                triggeredLockout = true,
                lockoutDurationMs = lockoutDurationMs,
            )
        } else {
            UnlockAttemptResult(
                failedAttempts = nextAttempts,
                lockoutUntilElapsedMs = 0L,
                lockoutRemainingMs = 0L,
                lockoutLevel = currentLockoutLevel,
                triggeredLockout = false,
                lockoutDurationMs = 0L,
            )
        }
    }

    fun isLockedOut(
        lockoutUntilElapsedMs: Long,
        currentElapsedMs: Long,
    ): Boolean = lockoutUntilElapsedMs > currentElapsedMs

    fun remainingLockoutMs(
        lockoutUntilElapsedMs: Long,
        currentElapsedMs: Long,
    ): Long = (lockoutUntilElapsedMs - currentElapsedMs).coerceAtLeast(0L)

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(java.util.Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
