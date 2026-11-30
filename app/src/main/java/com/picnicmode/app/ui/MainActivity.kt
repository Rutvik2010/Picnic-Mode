package com.picnicmode.app.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.picnicmode.app.BuildConfig
import com.picnicmode.app.PicnicModeApplication
import com.picnicmode.app.data.UserRole
import com.picnicmode.app.ui.screens.OnboardingScreen
import com.picnicmode.app.ui.screens.PicnicHomeScreen
import com.picnicmode.app.ui.screens.RoleSelectionScreen
import com.picnicmode.app.ui.screens.SessionReportScreen
import com.picnicmode.app.ui.screens.StudentActivationScreen
import com.picnicmode.app.ui.screens.TeacherScreen
import com.picnicmode.app.ui.theme.PicnicModeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: PicnicViewModel by viewModels {
        val app = application as PicnicModeApplication
        PicnicViewModel.Factory(applicationContext, app.container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleActivationIntent(intent)
        setContent {
            PicnicModeTheme {
                PicnicModeApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleActivationIntent(intent)
    }

    private fun handleActivationIntent(intent: Intent?) {
        val extras = extractDebugActivationExtras(intent, BuildConfig.DEBUG) ?: return
        extras.pinnedPublicKey?.let { key ->
            val app = application as PicnicModeApplication
            // Debug-only convenience for automated emulator testing
            kotlinx.coroutines.runBlocking {
                app.container.sessionManager.pinTeacherPublicKey(key)
            }
        }
        viewModel.activateFromQr(extras.rawQrJson, this)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDeviceState()
        val app = application as PicnicModeApplication
        if (viewModel.activeSession.value.isActive) {
            app.container.lockController.applyLockLayers(
                activity = this,
                selectedMusicPackage = viewModel.selectedMusicPackage.value,
            )
        }
    }

    data class DebugActivationExtras(
        val rawQrJson: String,
        val pinnedPublicKey: String?,
    )

    companion object {
        const val EXTRA_QR_BASE64 = "extra_qr_base64"
        const val EXTRA_PUB_KEY_BASE64 = "extra_pub_key_base64"

        fun extractDebugActivationExtras(
            intent: Intent?,
            isDebug: Boolean = BuildConfig.DEBUG,
        ): DebugActivationExtras? {
            if (!isDebug || intent == null) return null
            val qrBase64 = intent.getStringExtra(EXTRA_QR_BASE64) ?: return null
            val rawJson = runCatching {
                String(Base64.decode(qrBase64, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrNull() ?: return null
            val pubKey = intent.getStringExtra(EXTRA_PUB_KEY_BASE64)
            return DebugActivationExtras(rawQrJson = rawJson, pinnedPublicKey = pubKey)
        }
    }
}

@Composable
fun PicnicModeApp(viewModel: PicnicViewModel) {
    val userRole by viewModel.userRole.collectAsStateWithLifecycle()
    val onboardingCompleted by viewModel.onboardingCompleted.collectAsStateWithLifecycle()
    val hasTeacherPin by viewModel.hasTeacherPin.collectAsStateWithLifecycle()
    val teacherUnlocked by viewModel.teacherUnlocked.collectAsStateWithLifecycle()
    val teacherError by viewModel.teacherError.collectAsStateWithLifecycle()
    val teacherPublicKeyQr by viewModel.teacherPublicKeyQr.collectAsStateWithLifecycle()
    val generatedQrs by viewModel.generatedQrs.collectAsStateWithLifecycle()
    val signedChallengeResponseQr by viewModel.signedChallengeResponseQr.collectAsStateWithLifecycle()
    val pinnedTeacherPublicKey by viewModel.pinnedTeacherPublicKey.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    val remainingMs by viewModel.remainingMs.collectAsStateWithLifecycle()
    val lockStatus by viewModel.lockStatus.collectAsStateWithLifecycle()
    val installedMusicApps by viewModel.installedMusicApps.collectAsStateWithLifecycle()
    val selectedMusicPackage by viewModel.selectedMusicPackage.collectAsStateWithLifecycle()
    val studentError by viewModel.studentError.collectAsStateWithLifecycle()
    val unlockError by viewModel.unlockError.collectAsStateWithLifecycle()
    val studentChallengeQr by viewModel.studentChallengeQr.collectAsStateWithLifecycle()
    val lastUnlockedReport by viewModel.lastUnlockedReport.collectAsStateWithLifecycle()
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val activity = context as? Activity
    var showOnboardingManually by rememberSaveable { mutableStateOf(false) }
    var showReportsManually by rememberSaveable { mutableStateOf(false) }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        val contentModifier = Modifier.padding(innerPadding)

        when {
            activeSession.isActive -> {
                PicnicHomeScreen(
                    session = activeSession,
                    remainingMs = remainingMs,
                    lockStatus = lockStatus,
                    unlockError = unlockError,
                    challengeQrBitmap = studentChallengeQr,
                    isBusy = isBusy,
                    onLaunchCamera = { viewModel.launchCamera(context) },
                    onLaunchGallery = { viewModel.launchGallery(context) },
                    onLaunchMusic = { viewModel.launchMusic(context) },
                    onRequestPinning = { activity?.let { runCatching { it.startLockTask() } } },
                    onAttemptUnlock = { code, act ->
                        viewModel.attemptUnlock(code, act) { }
                    },
                    onStartChallengeUnlock = { viewModel.startChallengeUnlock() },
                    onVerifyChallengeResponse = { raw, act ->
                        viewModel.verifyChallengeResponse(raw, act) { }
                    },
                    onClearUnlockError = { viewModel.clearUnlockError() },
                    modifier = contentModifier,
                )
            }
            lastUnlockedReport != null || showReportsManually -> {
                SessionReportScreen(
                    latestReport = lastUnlockedReport,
                    allReports = reports,
                    onDone = {
                        viewModel.dismissReport()
                        showReportsManually = false
                    },
                    modifier = contentModifier,
                )
            }
            userRole == UserRole.UNSET -> {
                RoleSelectionScreen(
                    onSelectTeacher = { viewModel.selectRole(UserRole.TEACHER) },
                    onSelectStudent = { viewModel.selectRole(UserRole.STUDENT) },
                    modifier = contentModifier,
                )
            }
            userRole == UserRole.TEACHER -> {
                TeacherScreen(
                    hasPin = hasTeacherPin,
                    isUnlocked = teacherUnlocked,
                    errorMessage = teacherError,
                    teacherPublicKeyQr = teacherPublicKeyQr,
                    generatedQrs = generatedQrs,
                    signedChallengeResponseQr = signedChallengeResponseQr,
                    isBusy = isBusy,
                    onSetupPin = { viewModel.setupTeacherPin(it) },
                    onVerifyPin = { viewModel.verifyTeacherPin(it) },
                    onValidateUnlockCode = { viewModel.validateUnlockCode(it) },
                    onEvaluateStrength = { viewModel.evaluateUnlockStrength(it) },
                    onGeneratePassphrase = { viewModel.generatePassphrase() },
                    onGenerateQrs = { code, challengeOnly, endMs, names, count ->
                        viewModel.generateQrs(code, challengeOnly, endMs, names, count)
                    },
                    onSignStudentChallenge = { viewModel.signStudentChallenge(it) },
                    onClearSignedChallenge = { viewModel.clearSignedChallengeResponse() },
                    onExportPng = { viewModel.exportSinglePngUri(it) },
                    onExportPdf = { viewModel.exportAllPdfUri() },
                    onSwitchRole = { viewModel.resetRoleIfInactive() },
                    modifier = contentModifier,
                )
            }
            !onboardingCompleted || showOnboardingManually -> {
                OnboardingScreen(
                    lockStatus = lockStatus,
                    onRefreshStatus = { viewModel.refreshDeviceState() },
                    onContinue = {
                        viewModel.completeOnboarding()
                        showOnboardingManually = false
                    },
                    modifier = contentModifier,
                )
            }
            else -> {
                StudentActivationScreen(
                    lockStatus = lockStatus,
                    pinnedTeacherPublicKey = pinnedTeacherPublicKey,
                    installedMusicApps = installedMusicApps,
                    selectedMusicPackage = selectedMusicPackage,
                    errorMessage = studentError,
                    isBusy = isBusy,
                    hasPastReports = reports.isNotEmpty(),
                    onSelectMusicPackage = { viewModel.selectMusicPackage(it) },
                    onTeacherKeyScanned = { viewModel.pinTeacherPublicKeyFromQr(it) },
                    onQrScanned = { raw, act ->
                        viewModel.activateFromQr(raw, act)
                    },
                    onOpenPermissions = { showOnboardingManually = true },
                    onOpenReports = { showReportsManually = true },
                    onSwitchRole = { viewModel.resetRoleIfInactive() },
                    modifier = contentModifier,
                )
            }
        }
    }
}
