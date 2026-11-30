package com.picnicmode.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.picnicmode.app.crypto.PicnicCrypto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "picnic_prefs")

enum class UserRole {
    UNSET,
    TEACHER,
    STUDENT,
}

data class ActiveSessionState(
    val isActive: Boolean = false,
    val sessionId: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val hasUnlockHash: Boolean = false,
    val startWallMs: Long = 0L,
    val endWallMs: Long = 0L,
    val startElapsedMs: Long = 0L,
    val accumulatedElapsedMs: Long = 0L,
    val lastKnownWallMs: Long = 0L,
    val lastKnownElapsedMs: Long = 0L,
    val watchdogBounceCount: Int = 0,
    val clockTamperCount: Int = 0,
    val clockTamperDetected: Boolean = false,
    val failedUnlockAttempts: Int = 0,
    val lockoutUntilElapsedMs: Long = 0L,
    val lockoutRemainingMs: Long = 0L,
    val lockoutLevel: Int = 0,
)

class PicnicPreferences(private val context: Context) {
    private object Keys {
        val USER_ROLE = stringPreferencesKey("user_role")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val SELECTED_MUSIC_PKG = stringPreferencesKey("selected_music_pkg")
        val PINNED_TEACHER_PUB_KEY = stringPreferencesKey("pinned_teacher_pub_key")

        val TEACHER_PIN_HASH = stringPreferencesKey("teacher_pin_hash")
        val TEACHER_PIN_SALT = stringPreferencesKey("teacher_pin_salt")
        val TEACHER_PIN_ITER = intPreferencesKey("teacher_pin_iter")

        val SCHOOL_CODE_HASH = stringPreferencesKey("school_code_hash")
        val SCHOOL_CODE_SALT = stringPreferencesKey("school_code_salt")
        val SCHOOL_CODE_ITER = intPreferencesKey("school_code_iter")

        val SESSION_ACTIVE = booleanPreferencesKey("session_active")
        val SESSION_ID = stringPreferencesKey("session_id")
        val SESSION_STUDENT_ID = stringPreferencesKey("session_student_id")
        val SESSION_STUDENT_NAME = stringPreferencesKey("session_student_name")
        val SESSION_START_WALL = longPreferencesKey("session_start_wall")
        val SESSION_END_WALL = longPreferencesKey("session_end_wall")
        val SESSION_START_ELAPSED = longPreferencesKey("session_start_elapsed")
        val ACCUMULATED_ELAPSED = longPreferencesKey("accumulated_elapsed")
        val LAST_KNOWN_WALL = longPreferencesKey("last_known_wall")
        val LAST_KNOWN_ELAPSED = longPreferencesKey("last_known_elapsed")
        val WATCHDOG_BOUNCES = intPreferencesKey("watchdog_bounces")
        val CLOCK_TAMPER_COUNT = intPreferencesKey("clock_tamper_count")
        val CLOCK_TAMPER_DETECTED = booleanPreferencesKey("clock_tamper_detected")
        val FAILED_UNLOCK_ATTEMPTS = intPreferencesKey("failed_unlock_attempts")
        val LOCKOUT_UNTIL_ELAPSED = longPreferencesKey("lockout_until_elapsed")
        val LOCKOUT_REMAINING_MS = longPreferencesKey("lockout_remaining_ms")
        val LOCKOUT_LEVEL = intPreferencesKey("lockout_level")

        val PENDING_CHALLENGE = stringPreferencesKey("pending_challenge")
        val PENDING_CHALLENGE_AT = longPreferencesKey("pending_challenge_at")
    }

    val userRole: Flow<UserRole> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.USER_ROLE] ?: UserRole.UNSET.name
        runCatching { UserRole.valueOf(raw) }.getOrDefault(UserRole.UNSET)
    }

    val onboardingCompleted: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.ONBOARDING_COMPLETED] ?: false
    }

    val selectedMusicPackage: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.SELECTED_MUSIC_PKG]
    }

    val pinnedTeacherPublicKey: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.PINNED_TEACHER_PUB_KEY]
    }

    val hasTeacherPin: Flow<Boolean> = context.dataStore.data.map { prefs ->
        !prefs[Keys.TEACHER_PIN_HASH].isNullOrEmpty()
    }

    val activeSession: Flow<ActiveSessionState> = context.dataStore.data.map { prefs ->
        ActiveSessionState(
            isActive = prefs[Keys.SESSION_ACTIVE] ?: false,
            sessionId = prefs[Keys.SESSION_ID] ?: "",
            studentId = prefs[Keys.SESSION_STUDENT_ID] ?: "",
            studentName = prefs[Keys.SESSION_STUDENT_NAME] ?: "",
            hasUnlockHash = !prefs[Keys.SCHOOL_CODE_HASH].isNullOrEmpty(),
            startWallMs = prefs[Keys.SESSION_START_WALL] ?: 0L,
            endWallMs = prefs[Keys.SESSION_END_WALL] ?: 0L,
            startElapsedMs = prefs[Keys.SESSION_START_ELAPSED] ?: 0L,
            accumulatedElapsedMs = prefs[Keys.ACCUMULATED_ELAPSED] ?: 0L,
            lastKnownWallMs = prefs[Keys.LAST_KNOWN_WALL] ?: 0L,
            lastKnownElapsedMs = prefs[Keys.LAST_KNOWN_ELAPSED] ?: 0L,
            watchdogBounceCount = prefs[Keys.WATCHDOG_BOUNCES] ?: 0,
            clockTamperCount = prefs[Keys.CLOCK_TAMPER_COUNT] ?: 0,
            clockTamperDetected = prefs[Keys.CLOCK_TAMPER_DETECTED] ?: false,
            failedUnlockAttempts = prefs[Keys.FAILED_UNLOCK_ATTEMPTS] ?: 0,
            lockoutUntilElapsedMs = prefs[Keys.LOCKOUT_UNTIL_ELAPSED] ?: 0L,
            lockoutRemainingMs = prefs[Keys.LOCKOUT_REMAINING_MS] ?: 0L,
            lockoutLevel = prefs[Keys.LOCKOUT_LEVEL] ?: 0,
        )
    }

    suspend fun setUserRole(role: UserRole) {
        context.dataStore.edit { it[Keys.USER_ROLE] = role.name }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setSelectedMusicPackage(packageName: String) {
        context.dataStore.edit { it[Keys.SELECTED_MUSIC_PKG] = packageName }
    }

    suspend fun setPinnedTeacherPublicKey(publicKeyBase64: String?) {
        context.dataStore.edit {
            if (publicKeyBase64.isNullOrBlank()) {
                it.remove(Keys.PINNED_TEACHER_PUB_KEY)
            } else {
                it[Keys.PINNED_TEACHER_PUB_KEY] = publicKeyBase64
            }
        }
    }

    suspend fun getPinnedTeacherPublicKey(): String? {
        return context.dataStore.data.first()[Keys.PINNED_TEACHER_PUB_KEY]
    }

    suspend fun setTeacherPinHash(hash: PicnicCrypto.SecretHash) {
        context.dataStore.edit {
            it[Keys.TEACHER_PIN_HASH] = hash.hashBase64
            it[Keys.TEACHER_PIN_SALT] = hash.saltBase64
            it[Keys.TEACHER_PIN_ITER] = hash.iterations
        }
    }

    suspend fun getTeacherPinHash(): PicnicCrypto.SecretHash? {
        val prefs = context.dataStore.data.first()
        val hash = prefs[Keys.TEACHER_PIN_HASH] ?: return null
        val salt = prefs[Keys.TEACHER_PIN_SALT] ?: return null
        val iter = prefs[Keys.TEACHER_PIN_ITER] ?: PicnicCrypto.DEFAULT_ITERATIONS
        return PicnicCrypto.SecretHash(hash, salt, iter)
    }

    suspend fun setSchoolCodeHash(hash: PicnicCrypto.SecretHash?) {
        context.dataStore.edit {
            if (hash == null) {
                it.remove(Keys.SCHOOL_CODE_HASH)
                it.remove(Keys.SCHOOL_CODE_SALT)
                it.remove(Keys.SCHOOL_CODE_ITER)
            } else {
                it[Keys.SCHOOL_CODE_HASH] = hash.hashBase64
                it[Keys.SCHOOL_CODE_SALT] = hash.saltBase64
                it[Keys.SCHOOL_CODE_ITER] = hash.iterations
            }
        }
    }

    suspend fun getSchoolCodeHash(): PicnicCrypto.SecretHash? {
        val prefs = context.dataStore.data.first()
        val hash = prefs[Keys.SCHOOL_CODE_HASH] ?: return null
        val salt = prefs[Keys.SCHOOL_CODE_SALT] ?: return null
        val iter = prefs[Keys.SCHOOL_CODE_ITER] ?: PicnicCrypto.DEFAULT_ITERATIONS
        return PicnicCrypto.SecretHash(hash, salt, iter)
    }

    suspend fun startSession(
        sessionId: String,
        studentId: String,
        studentName: String,
        startWallMs: Long,
        endWallMs: Long,
        startElapsedMs: Long,
    ) {
        context.dataStore.edit {
            it[Keys.SESSION_ACTIVE] = true
            it[Keys.SESSION_ID] = sessionId
            it[Keys.SESSION_STUDENT_ID] = studentId
            it[Keys.SESSION_STUDENT_NAME] = studentName
            it[Keys.SESSION_START_WALL] = startWallMs
            it[Keys.SESSION_END_WALL] = endWallMs
            it[Keys.SESSION_START_ELAPSED] = startElapsedMs
            it[Keys.ACCUMULATED_ELAPSED] = 0L
            it[Keys.LAST_KNOWN_WALL] = startWallMs
            it[Keys.LAST_KNOWN_ELAPSED] = startElapsedMs
            it[Keys.WATCHDOG_BOUNCES] = 0
            it[Keys.CLOCK_TAMPER_COUNT] = 0
            it[Keys.CLOCK_TAMPER_DETECTED] = false
            it[Keys.FAILED_UNLOCK_ATTEMPTS] = 0
            it[Keys.LOCKOUT_UNTIL_ELAPSED] = 0L
            it[Keys.LOCKOUT_REMAINING_MS] = 0L
            it[Keys.LOCKOUT_LEVEL] = 0
            it.remove(Keys.PENDING_CHALLENGE)
            it.remove(Keys.PENDING_CHALLENGE_AT)
        }
    }

    suspend fun setPendingChallenge(challenge: String, createdAtMs: Long) {
        context.dataStore.edit {
            it[Keys.PENDING_CHALLENGE] = challenge
            it[Keys.PENDING_CHALLENGE_AT] = createdAtMs
        }
    }

    suspend fun getPendingChallenge(): Pair<String, Long>? {
        val prefs = context.dataStore.data.first()
        val ch = prefs[Keys.PENDING_CHALLENGE] ?: return null
        val at = prefs[Keys.PENDING_CHALLENGE_AT] ?: return null
        return ch to at
    }

    suspend fun clearPendingChallenge() {
        context.dataStore.edit {
            it.remove(Keys.PENDING_CHALLENGE)
            it.remove(Keys.PENDING_CHALLENGE_AT)
        }
    }

    suspend fun updateClockAnchor(
        wallMs: Long,
        elapsedMs: Long,
        accumulatedElapsedMs: Long,
        lockoutUntilElapsedMs: Long,
        lockoutRemainingMs: Long,
    ) {
        context.dataStore.edit {
            it[Keys.LAST_KNOWN_WALL] = wallMs
            it[Keys.LAST_KNOWN_ELAPSED] = elapsedMs
            it[Keys.ACCUMULATED_ELAPSED] = accumulatedElapsedMs
            it[Keys.LOCKOUT_UNTIL_ELAPSED] = lockoutUntilElapsedMs
            it[Keys.LOCKOUT_REMAINING_MS] = lockoutRemainingMs
        }
    }

    suspend fun recordClockTamper() {
        context.dataStore.edit {
            it[Keys.CLOCK_TAMPER_DETECTED] = true
            it[Keys.CLOCK_TAMPER_COUNT] = (it[Keys.CLOCK_TAMPER_COUNT] ?: 0) + 1
        }
    }

    suspend fun incrementWatchdogBounce() {
        context.dataStore.edit {
            it[Keys.WATCHDOG_BOUNCES] = (it[Keys.WATCHDOG_BOUNCES] ?: 0) + 1
        }
    }

    suspend fun updateUnlockAttempts(
        failedAttempts: Int,
        lockoutUntilElapsedMs: Long,
        lockoutRemainingMs: Long,
        lockoutLevel: Int,
    ) {
        context.dataStore.edit {
            it[Keys.FAILED_UNLOCK_ATTEMPTS] = failedAttempts
            it[Keys.LOCKOUT_UNTIL_ELAPSED] = lockoutUntilElapsedMs
            it[Keys.LOCKOUT_REMAINING_MS] = lockoutRemainingMs
            it[Keys.LOCKOUT_LEVEL] = lockoutLevel
        }
    }

    suspend fun clearSession() {
        context.dataStore.edit {
            it[Keys.SESSION_ACTIVE] = false
            it.remove(Keys.SESSION_ID)
            it.remove(Keys.SCHOOL_CODE_HASH)
            it.remove(Keys.SCHOOL_CODE_SALT)
            it.remove(Keys.SCHOOL_CODE_ITER)
            it.remove(Keys.PENDING_CHALLENGE)
            it.remove(Keys.PENDING_CHALLENGE_AT)
            it[Keys.FAILED_UNLOCK_ATTEMPTS] = 0
            it[Keys.LOCKOUT_UNTIL_ELAPSED] = 0L
            it[Keys.LOCKOUT_REMAINING_MS] = 0L
            it[Keys.LOCKOUT_LEVEL] = 0
        }
    }
}
