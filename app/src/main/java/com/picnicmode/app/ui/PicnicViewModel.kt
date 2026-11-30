package com.picnicmode.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.picnicmode.app.BuildConfig
import com.picnicmode.app.PicnicAppContainer
import com.picnicmode.app.crypto.PicnicCrypto
import com.picnicmode.app.data.ActiveSessionState
import com.picnicmode.app.data.SessionReportEntity
import com.picnicmode.app.data.UserRole
import com.picnicmode.app.lock.LockLayerStatus
import com.picnicmode.app.lock.MusicAppOption
import com.picnicmode.app.qr.GeneratedStudentQr
import com.picnicmode.app.qr.TeacherPublicKeyQr
import com.picnicmode.app.session.ActivationResult
import com.picnicmode.app.session.SessionPolicy
import com.picnicmode.app.session.UnlockResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PicnicViewModel(
    private val appContext: Context,
    private val container: PicnicAppContainer,
) : ViewModel() {

    val userRole: StateFlow<UserRole> = container.prefs.userRole.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserRole.UNSET,
    )

    val onboardingCompleted: StateFlow<Boolean> = container.prefs.onboardingCompleted.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        false,
    )

    val hasTeacherPin: StateFlow<Boolean> = container.prefs.hasTeacherPin.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        false,
    )

    val selectedMusicPackage: StateFlow<String?> = container.prefs.selectedMusicPackage.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null,
    )

    val pinnedTeacherPublicKey: StateFlow<String?> = container.sessionManager.pinnedTeacherPublicKey
        .map { debugKey ->
            if (!BuildConfig.DEBUG) {
                BuildConfig.PINNED_TEACHER_KEY.takeIf { it.isNotBlank() }
            } else {
                debugKey?.takeIf { it.isNotBlank() }
                    ?: BuildConfig.PINNED_TEACHER_KEY.takeIf { it.isNotBlank() }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            BuildConfig.PINNED_TEACHER_KEY.takeIf { it.isNotBlank() },
        )

    val activeSession: StateFlow<ActiveSessionState> = container.sessionManager.activeSession.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ActiveSessionState(),
    )

    val reports: StateFlow<List<SessionReportEntity>> = container.sessionManager.reports.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList(),
    )

    private val _lockStatus = MutableStateFlow(container.lockController.inspectStatus())
    val lockStatus: StateFlow<LockLayerStatus> = _lockStatus.asStateFlow()

    private val _installedMusicApps = MutableStateFlow(container.packageResolver.resolveInstalledMusicApps())
    val installedMusicApps: StateFlow<List<MusicAppOption>> = _installedMusicApps.asStateFlow()

    private val _remainingMs = MutableStateFlow(0L)
    val remainingMs: StateFlow<Long> = _remainingMs.asStateFlow()

    private val _teacherUnlocked = MutableStateFlow(false)
    val teacherUnlocked: StateFlow<Boolean> = _teacherUnlocked.asStateFlow()

    private val _teacherError = MutableStateFlow<String?>(null)
    val teacherError: StateFlow<String?> = _teacherError.asStateFlow()

    private val _teacherPublicKeyQr = MutableStateFlow<Bitmap?>(null)
    val teacherPublicKeyQr: StateFlow<Bitmap?> = _teacherPublicKeyQr.asStateFlow()

    private val _teacherPublicKeyText = MutableStateFlow<String?>(null)
    val teacherPublicKeyText: StateFlow<String?> = _teacherPublicKeyText.asStateFlow()

    private val _generatedQrs = MutableStateFlow<List<GeneratedStudentQr>>(emptyList())
    val generatedQrs: StateFlow<List<GeneratedStudentQr>> = _generatedQrs.asStateFlow()

    private val _signedChallengeResponseQr = MutableStateFlow<Bitmap?>(null)
    val signedChallengeResponseQr: StateFlow<Bitmap?> = _signedChallengeResponseQr.asStateFlow()

    private val _studentError = MutableStateFlow<String?>(null)
    val studentError: StateFlow<String?> = _studentError.asStateFlow()

    private val _unlockError = MutableStateFlow<String?>(null)
    val unlockError: StateFlow<String?> = _unlockError.asStateFlow()

    private val _studentChallengeQr = MutableStateFlow<Bitmap?>(null)
    val studentChallengeQr: StateFlow<Bitmap?> = _studentChallengeQr.asStateFlow()

    val lastUnlockedReport: StateFlow<SessionReportEntity?> = container.sessionManager.recentFinishedReport

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    init {
        viewModelScope.launch {
            while (isActive) {
                val session = activeSession.value
                if (session.isActive) {
                    val eval = container.sessionManager.tickAndAutoUnlockIfNeeded()
                    if (eval != null) {
                        _remainingMs.value = eval.remainingMs
                    }
                    _lockStatus.value = container.lockController.inspectStatus()
                }
                delay(1000L)
            }
        }
    }

    fun refreshDeviceState() {
        _lockStatus.value = container.lockController.inspectStatus()
        _installedMusicApps.value = container.packageResolver.resolveInstalledMusicApps()
    }

    fun selectRole(role: UserRole) {
        viewModelScope.launch {
            container.prefs.setUserRole(role)
        }
    }

    fun resetRoleIfInactive() {
        if (activeSession.value.isActive) return
        viewModelScope.launch {
            _teacherUnlocked.value = false
            container.prefs.setUserRole(UserRole.UNSET)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            container.prefs.setOnboardingCompleted(true)
        }
    }

    fun setupTeacherPin(pin: String) {
        val trimmed = pin.trim()
        if (trimmed.length < 4) {
            _teacherError.value = "PIN must be at least 4 digits."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _teacherError.value = null
            val hash = withContext(Dispatchers.Default) {
                container.crypto.hashSecret(trimmed)
            }
            container.prefs.setTeacherPinHash(hash)
            ensureTeacherPublicKeyQr()
            _teacherUnlocked.value = true
            _isBusy.value = false
        }
    }

    fun verifyTeacherPin(pin: String) {
        viewModelScope.launch {
            _isBusy.value = true
            _teacherError.value = null
            val stored = container.prefs.getTeacherPinHash()
            val ok = withContext(Dispatchers.Default) {
                stored != null && container.crypto.verifySecret(pin.trim(), stored)
            }
            if (ok) {
                ensureTeacherPublicKeyQr()
                _teacherUnlocked.value = true
            } else {
                _teacherError.value = "Incorrect teacher PIN."
            }
            _isBusy.value = false
        }
    }

    private suspend fun ensureTeacherPublicKeyQr() {
        if (_teacherPublicKeyQr.value != null) return
        val (pubKey, bmp) = withContext(Dispatchers.Default) {
            val key = container.teacherSigner.publicKeyBase64()
            val qrJson = TeacherPublicKeyQr(publicKeyBase64 = key).toJson()
            key to container.qrGenerator.renderQrBitmap(qrJson, sizePx = 420)
        }
        _teacherPublicKeyText.value = pubKey
        _teacherPublicKeyQr.value = bmp
    }

    fun validateUnlockCode(code: String): PicnicCrypto.UnlockCodeValidation =
        container.crypto.validateUnlockCode(code)

    fun evaluateUnlockStrength(code: String): PicnicCrypto.StrengthLevel =
        container.crypto.evaluateStrength(code)

    fun generatePassphrase(): String = container.crypto.generatePassphrase(4)

    fun generateQrs(
        unlockCode: String,
        useChallengeResponseOnly: Boolean,
        endTimeMs: Long,
        studentNamesRaw: String,
        studentCountRaw: String,
    ) {
        val effectiveCode = if (useChallengeResponseOnly) {
            null
        } else {
            val validation = container.crypto.validateUnlockCode(unlockCode)
            if (!validation.isValid) {
                _teacherError.value = validation.errorMessage
                return
            }
            unlockCode.trim()
        }

        val now = System.currentTimeMillis()
        if (endTimeMs <= now) {
            _teacherError.value = "End time must be in the future."
            return
        }

        val names = studentNamesRaw
            .split(",", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty {
                val count = studentCountRaw.toIntOrNull()?.coerceIn(1, 100) ?: 1
                (1..count).map { "Student $it" }
            }

        viewModelScope.launch {
            _isBusy.value = true
            _teacherError.value = null
            val items = withContext(Dispatchers.Default) {
                val payloads = container.qrGenerator.generateSignedPayloads(
                    studentNames = names,
                    unlockCode = effectiveCode,
                    startTimeMs = now,
                    endTimeMs = endTimeMs,
                    signer = container.teacherSigner,
                )
                payloads.map { payload ->
                    GeneratedStudentQr(
                        payload = payload,
                        bitmap = container.qrGenerator.renderQrBitmap(payload.toJson()),
                    )
                }
            }
            _generatedQrs.value = items
            _isBusy.value = false
        }
    }

    fun signStudentChallenge(rawChallengeJson: String) {
        viewModelScope.launch {
            _teacherError.value = null
            val parsed = com.picnicmode.app.qr.ChallengeQr.fromJson(rawChallengeJson)
            if (parsed == null) {
                _teacherError.value = "Invalid student challenge QR."
                return@launch
            }
            val bmp = withContext(Dispatchers.Default) {
                val response = container.qrGenerator.signChallenge(parsed, container.teacherSigner)
                container.qrGenerator.renderQrBitmap(response.toJson(), sizePx = 420)
            }
            _signedChallengeResponseQr.value = bmp
        }
    }

    fun clearSignedChallengeResponse() {
        _signedChallengeResponseQr.value = null
    }

    suspend fun exportSinglePngUri(item: GeneratedStudentQr): Uri = withContext(Dispatchers.IO) {
        val file = container.qrGenerator.exportQrToPng(appContext, item)
        FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
    }

    suspend fun exportAllPdfUri(): Uri? = withContext(Dispatchers.IO) {
        val items = _generatedQrs.value
        if (items.isEmpty()) return@withContext null
        val file = container.qrGenerator.exportQrsToPdf(appContext, items)
        FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
    }

    fun selectMusicPackage(packageName: String) {
        viewModelScope.launch {
            container.prefs.setSelectedMusicPackage(packageName)
        }
    }

    fun clearStudentError() {
        _studentError.value = null
    }

    fun activateFromQr(
        rawQrJson: String,
        activity: Activity?,
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _studentError.value = null
            val result = withContext(Dispatchers.Default) {
                container.sessionManager.verifyAndActivateQr(
                    rawQrJson = rawQrJson,
                    selectedMusicPackage = selectedMusicPackage.value
                        ?: _installedMusicApps.value.firstOrNull()?.packageName,
                    activity = activity,
                )
            }
            when (result) {
                is ActivationResult.Success -> {
                    _remainingMs.value = (result.session.endWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
                    refreshDeviceState()
                }
                is ActivationResult.Error -> {
                    _studentError.value = result.message
                }
            }
            _isBusy.value = false
        }
    }

    fun clearUnlockError() {
        _unlockError.value = null
    }

    fun attemptUnlock(
        unlockCode: String,
        activity: Activity?,
        onUnlocked: () -> Unit,
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _unlockError.value = null
            val result = withContext(Dispatchers.Default) {
                container.sessionManager.attemptUnlock(
                    enteredUnlockCode = unlockCode,
                    activity = activity,
                )
            }
            handleUnlockResult(result, onUnlocked)
            _isBusy.value = false
        }
    }

    fun startChallengeUnlock() {
        viewModelScope.launch {
            _unlockError.value = null
            val challenge = container.sessionManager.createUnlockChallenge()
            if (challenge == null) {
                _unlockError.value = "No active session for challenge-response."
                return@launch
            }
            val bmp = withContext(Dispatchers.Default) {
                container.qrGenerator.renderQrBitmap(challenge.toJson(), sizePx = 420)
            }
            _studentChallengeQr.value = bmp
        }
    }

    fun verifyChallengeResponse(
        rawResponseJson: String,
        activity: Activity?,
        onUnlocked: () -> Unit,
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _unlockError.value = null
            val result = withContext(Dispatchers.Default) {
                container.sessionManager.verifyChallengeResponseAndUnlock(
                    rawResponseJson = rawResponseJson,
                    activity = activity,
                )
            }
            handleUnlockResult(result, onUnlocked)
            _isBusy.value = false
        }
    }

    private fun handleUnlockResult(
        result: UnlockResult,
        onUnlocked: () -> Unit,
    ) {
        when (result) {
            is UnlockResult.Success -> {
                _studentChallengeQr.value = null
                refreshDeviceState()
                onUnlocked()
            }
            is UnlockResult.WrongCode -> {
                _unlockError.value = if (result.lockoutDurationMs > 0L) {
                    val secs = result.lockoutDurationMs / 1000L
                    "Too many wrong attempts. Locked out for ${secs}s."
                } else {
                    "Wrong unlock code. ${result.remainingAttemptsBeforeLockout} attempt(s) left before lockout."
                }
            }
            is UnlockResult.LockedOut -> {
                val formatted = SessionPolicy.formatDuration(result.remainingLockoutMs)
                _unlockError.value = "Locked out. Try again in $formatted."
            }
            is UnlockResult.Error -> {
                _unlockError.value = result.message
            }
        }
    }

    fun dismissReport() {
        container.sessionManager.dismissRecentReport()
    }

    fun launchCamera(context: Context) {
        val intent = container.packageResolver.buildLaunchCameraIntent() ?: return
        runCatching { context.startActivity(intent) }
    }

    fun launchGallery(context: Context) {
        val intent = container.packageResolver.buildLaunchGalleryIntent() ?: return
        runCatching { context.startActivity(intent) }
    }

    fun launchMusic(context: Context) {
        val intent = container.packageResolver.buildLaunchMusicIntent(selectedMusicPackage.value) ?: return
        runCatching { context.startActivity(intent) }
    }

    fun currentLockoutRemainingMs(): Long {
        val session = activeSession.value
        return SessionPolicy.remainingLockoutMs(session.lockoutUntilElapsedMs, SystemClock.elapsedRealtime())
    }

    class Factory(
        private val appContext: Context,
        private val container: PicnicAppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PicnicViewModel(appContext, container) as T
        }
    }
}
