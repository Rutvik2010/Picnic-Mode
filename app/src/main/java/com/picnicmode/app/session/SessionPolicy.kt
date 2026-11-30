package com.picnicmode.app.session

object SessionPolicy {
    const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5
    const val BASE_LOCKOUT_MS = 60_000L // 1 minute
    const val CLOCK_BACKWARDS_TOLERANCE_MS = 60_000L // 1 minute

    data class ClockEvalResult(
        val remainingMs: Long,
        val isExpired: Boolean,
        val tamperDetectedThisTick: Boolean,
    )

    data class UnlockAttemptResult(
        val failedAttempts: Int,
        val lockoutUntilElapsedMs: Long,
        val lockoutLevel: Int,
        val triggeredLockout: Boolean,
        val lockoutDurationMs: Long,
    )

    fun evaluateClockAndRemaining(
        startWallMs: Long,
        endWallMs: Long,
        startElapsedMs: Long,
        lastKnownWallMs: Long,
        lastKnownElapsedMs: Long,
        alreadyTampered: Boolean,
        currentWallMs: Long,
        currentElapsedMs: Long,
    ): ClockEvalResult {
        val elapsedSinceLast = (currentElapsedMs - lastKnownElapsedMs).coerceAtLeast(0L)
        val expectedWallMs = lastKnownWallMs + elapsedSinceLast
        val tamperDetectedThisTick = currentWallMs + CLOCK_BACKWARDS_TOLERANCE_MS < expectedWallMs

        val effectiveTampered = alreadyTampered || tamperDetectedThisTick
        val totalDurationMs = (endWallMs - startWallMs).coerceAtLeast(0L)
        val elapsedTotalMs = (currentElapsedMs - startElapsedMs).coerceAtLeast(0L)
        val remainingByElapsed = (totalDurationMs - elapsedTotalMs).coerceAtLeast(0L)
        val remainingByWall = (endWallMs - currentWallMs).coerceAtLeast(0L)

        // If clock was tampered with, trust monotonic elapsedRealtime rather than wall clock.
        val remainingMs = if (effectiveTampered) {
            remainingByElapsed
        } else {
            remainingByWall
        }

        return ClockEvalResult(
            remainingMs = remainingMs,
            isExpired = remainingMs <= 0L,
            tamperDetectedThisTick = tamperDetectedThisTick,
        )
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
                lockoutLevel = currentLockoutLevel + 1,
                triggeredLockout = true,
                lockoutDurationMs = lockoutDurationMs,
            )
        } else {
            UnlockAttemptResult(
                failedAttempts = nextAttempts,
                lockoutUntilElapsedMs = 0L,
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
