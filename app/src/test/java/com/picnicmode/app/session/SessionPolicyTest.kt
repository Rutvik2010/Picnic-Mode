package com.picnicmode.app.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPolicyTest {
    @Test
    fun `rate limiter locks out after 5 wrong attempts and doubles each lockout`() {
        var attempts = 0
        var level = 0
        var now = 10_000L

        repeat(4) {
            val res = SessionPolicy.evaluateWrongUnlockAttempt(attempts, level, now)
            assertFalse(res.triggeredLockout)
            attempts = res.failedAttempts
            level = res.lockoutLevel
        }

        // 5th wrong attempt triggers 1-minute (60_000ms) lockout
        val firstLockout = SessionPolicy.evaluateWrongUnlockAttempt(attempts, level, now)
        assertTrue(firstLockout.triggeredLockout)
        assertEquals(60_000L, firstLockout.lockoutDurationMs)
        assertTrue(SessionPolicy.isLockedOut(firstLockout.lockoutUntilElapsedMs, now + 30_000L))
        assertFalse(SessionPolicy.isLockedOut(firstLockout.lockoutUntilElapsedMs, now + 60_000L))

        // Next 5 wrong attempts double to 2 minutes (120_000ms)
        attempts = firstLockout.failedAttempts
        level = firstLockout.lockoutLevel
        now += 70_000L
        repeat(4) {
            val res = SessionPolicy.evaluateWrongUnlockAttempt(attempts, level, now)
            attempts = res.failedAttempts
            level = res.lockoutLevel
        }
        val secondLockout = SessionPolicy.evaluateWrongUnlockAttempt(attempts, level, now)
        assertTrue(secondLockout.triggeredLockout)
        assertEquals(120_000L, secondLockout.lockoutDurationMs)
    }

    @Test
    fun `clock tamper detected when wall clock moves backwards and session stays active`() {
        val startWall = 1_700_000_000_000L
        val endWall = startWall + 3_600_000L // 1 hour session
        val startElapsed = 500_000L

        // 10 minutes pass normally
        val normal = SessionPolicy.evaluateClockAndRemaining(
            startWallMs = startWall,
            endWallMs = endWall,
            startElapsedMs = startElapsed,
            lastKnownWallMs = startWall,
            lastKnownElapsedMs = startElapsed,
            alreadyTampered = false,
            currentWallMs = startWall + 600_000L,
            currentElapsedMs = startElapsed + 600_000L,
        )
        assertFalse(normal.tamperDetectedThisTick)
        assertFalse(normal.isExpired)
        assertEquals(3_000_000L, normal.remainingMs)

        // Student sets wall clock backwards by 2 hours!
        val tampered = SessionPolicy.evaluateClockAndRemaining(
            startWallMs = startWall,
            endWallMs = endWall,
            startElapsedMs = startElapsed,
            lastKnownWallMs = startWall + 600_000L,
            lastKnownElapsedMs = startElapsed + 600_000L,
            alreadyTampered = false,
            currentWallMs = startWall - 7_200_000L,
            currentElapsedMs = startElapsed + 605_000L,
        )
        assertTrue(tampered.tamperDetectedThisTick)
        assertFalse(tampered.isExpired)
        // Uses monotonic elapsed time: 3_600_000 - 605_000 = 2_995_000
        assertEquals(2_995_000L, tampered.remainingMs)
    }

    @Test
    fun `countdown expires when end time is reached`() {
        val startWall = 1_700_000_000_000L
        val endWall = startWall + 60_000L
        val startElapsed = 10_000L

        val expired = SessionPolicy.evaluateClockAndRemaining(
            startWallMs = startWall,
            endWallMs = endWall,
            startElapsedMs = startElapsed,
            lastKnownWallMs = startWall,
            lastKnownElapsedMs = startElapsed,
            alreadyTampered = false,
            currentWallMs = endWall + 1_000L,
            currentElapsedMs = startElapsed + 61_000L,
        )
        assertTrue(expired.isExpired)
        assertEquals(0L, expired.remainingMs)
    }

    @Test
    fun `formatDuration formats minutes and hours cleanly`() {
        assertEquals("05:09", SessionPolicy.formatDuration(309_000L))
        assertEquals("01:02:03", SessionPolicy.formatDuration(3_723_000L))
    }
}
