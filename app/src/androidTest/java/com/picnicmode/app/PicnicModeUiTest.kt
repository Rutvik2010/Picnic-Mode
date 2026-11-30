package com.picnicmode.app

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.picnicmode.app.crypto.PicnicCrypto
import com.picnicmode.app.data.UserRole
import com.picnicmode.app.qr.QrDecoder
import com.picnicmode.app.qr.TeacherPublicKeyQr
import com.picnicmode.app.session.ActivationResult
import com.picnicmode.app.session.PinKeyResult
import com.picnicmode.app.session.UnlockResult
import com.picnicmode.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PicnicModeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var app: PicnicModeApplication

    @Before
    fun resetState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        app = context as PicnicModeApplication
        runBlocking {
            app.container.prefs.clearSession()
            app.container.prefs.setUserRole(UserRole.UNSET)
            app.container.prefs.setOnboardingCompleted(false)
            app.container.prefs.setPinnedTeacherPublicKey(null)
            app.container.sessionManager.dismissRecentReport()
        }
    }

    @Test
    fun onboardingAndRoleSelectionFlow() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("role_student_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("onboarding_continue_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pinned_key_status").assertIsDisplayed()
    }

    @Test
    fun teacherRejectsWeakCodeAndGeneratesSignedQrWithPassphrase() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("role_teacher_btn").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("teacher_pin_input").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("teacher_pin_input").performTextInput("1234")
        composeRule.onNodeWithTag("teacher_pin_submit").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("generate_qrs_btn").fetchSemanticsNodes().isNotEmpty()
        }

        // Weak code rejected
        composeRule.onNodeWithTag("teacher_unlock_code_input").performTextInput("password")
        composeRule.onNodeWithTag("teacher_code_validation_error").assertIsDisplayed()

        // Generate 4-word passphrase and create signed QR
        composeRule.onNodeWithTag("generate_passphrase_btn").performClick()
        composeRule.onNodeWithTag("generate_qrs_btn").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithTag("generated_qr_card_STU-001").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("generated_qr_card_STU-001").assertIsDisplayed()
    }

    @Test
    fun studentActivationHomeButtonsWrongCodeAndUnlock() {
        val unlockCode = "maple-river-cloud-stone"
        val now = System.currentTimeMillis()
        val pubKeyQr = TeacherPublicKeyQr(publicKeyBase64 = app.container.teacherSigner.publicKeyBase64()).toJson()
        val payload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Test Student"),
            unlockCode = unlockCode,
            startTimeMs = now,
            endTimeMs = now + 600_000L,
            signer = app.container.teacherSigner,
        ).first()

        val qrJson = payload.toJson()
        assertFalse("Plain unlock code must never appear in QR", qrJson.contains(unlockCode))

        // Render to QR bitmap and decode via ZXing to test full image-to-scanner pipeline
        val bitmap = app.container.qrGenerator.renderQrBitmap(qrJson)
        val decodedJson = QrDecoder.decodeBitmap(bitmap)
        assertNotNull(decodedJson)

        runBlocking {
            val pinRes = app.container.sessionManager.pinTeacherPublicKeyFromQr(pubKeyQr)
            assertTrue(pinRes is PinKeyResult.Success)
            val res = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = decodedJson!!,
                selectedMusicPackage = null,
            )
            assertTrue(res is ActivationResult.Success)
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("picnic_btn_camera").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify only the 3 app buttons + countdown + exit button are shown
        composeRule.onNodeWithTag("picnic_btn_camera").assertIsDisplayed()
        composeRule.onNodeWithTag("picnic_btn_gallery").assertIsDisplayed()
        composeRule.onNodeWithTag("picnic_btn_music").assertIsDisplayed()
        composeRule.onNodeWithTag("picnic_countdown").assertIsDisplayed()

        // Open unlock dialog and test wrong code rejection
        composeRule.onNodeWithTag("exit_picnic_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("unlock_code_input").performTextInput("wrong-unlock-code")
        composeRule.onNodeWithTag("unlock_confirm_btn").performClick()

        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithTag("unlock_error_text").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("unlock_error_text").assertIsDisplayed()

        // Replace with correct unlock code and verify unlock -> SessionReportScreen
        composeRule.onNodeWithTag("unlock_code_input").performTextReplacement(unlockCode)
        composeRule.onNodeWithTag("unlock_confirm_btn").performClick()

        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithTag("report_done_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("report_done_btn").assertIsDisplayed()
    }

    @Test
    fun autoUnlockAtEndTime() {
        val now = System.currentTimeMillis()
        val payload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Auto Unlock Student"),
            unlockCode = null,
            startTimeMs = now,
            endTimeMs = now + 2_500L,
            signer = app.container.teacherSigner,
        ).first()

        runBlocking {
            app.container.sessionManager.pinTeacherPublicKey(app.container.teacherSigner.publicKeyBase64())
            val res = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = payload.toJson(),
                selectedMusicPackage = null,
            )
            assertTrue(res is ActivationResult.Success)
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("picnic_btn_camera").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("report_done_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("report_done_btn").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun rejectsForgedTamperedExpiredAndReplayedQr() {
        val now = System.currentTimeMillis()
        val attackerSigner = PicnicCrypto.InMemoryTeacherSigner()

        val validPayload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Replay Student"),
            unlockCode = null,
            startTimeMs = now,
            endTimeMs = now + 60_000L,
            signer = app.container.teacherSigner,
        ).first()

        val forgedPayload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Forged Student"),
            unlockCode = null,
            startTimeMs = now,
            endTimeMs = now + 60_000L,
            signer = attackerSigner,
        ).first()

        val expiredPayload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Expired Student"),
            unlockCode = null,
            startTimeMs = now - 120_000L,
            endTimeMs = now - 60_000L,
            signer = app.container.teacherSigner,
        ).first()

        runBlocking {
            app.container.sessionManager.pinTeacherPublicKey(app.container.teacherSigner.publicKeyBase64())

            val forged = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = forgedPayload.toJson(),
                selectedMusicPackage = null,
            )
            assertTrue(forged is ActivationResult.Error)

            val tampered = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = validPayload.copy(name = "Hacker").toJson(),
                selectedMusicPackage = null,
            )
            assertTrue(tampered is ActivationResult.Error)

            val expired = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = expiredPayload.toJson(),
                selectedMusicPackage = null,
            )
            assertTrue(expired is ActivationResult.Error)

            val firstUse = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = validPayload.toJson(),
                selectedMusicPackage = null,
            )
            assertTrue(firstUse is ActivationResult.Success)

            // Unlock via challenge-response so we can test replay of activation QR
            val ch = app.container.sessionManager.createUnlockChallenge()!!
            val resp = app.container.qrGenerator.signChallenge(ch, app.container.teacherSigner)
            val unlock = app.container.sessionManager.verifyChallengeResponseAndUnlock(resp.toJson())
            assertTrue(unlock is UnlockResult.Success)

            val replay = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = validPayload.toJson(),
                selectedMusicPackage = null,
            )
            assertTrue(replay is ActivationResult.Error)
        }
    }

    @Test
    fun challengeResponseHappyPathAndReplayRejection() {
        val now = System.currentTimeMillis()
        val payload1 = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Challenge Student 1"),
            unlockCode = null,
            startTimeMs = now,
            endTimeMs = now + 60_000L,
            signer = app.container.teacherSigner,
        ).first()
        val payload2 = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Challenge Student 2"),
            unlockCode = null,
            startTimeMs = now,
            endTimeMs = now + 60_000L,
            signer = app.container.teacherSigner,
        ).first()

        runBlocking {
            app.container.sessionManager.pinTeacherPublicKey(app.container.teacherSigner.publicKeyBase64())
            assertTrue(app.container.sessionManager.verifyAndActivateQr(payload1.toJson(), null) is ActivationResult.Success)

            val challenge = app.container.sessionManager.createUnlockChallenge()
            assertNotNull(challenge)
            val responseJson = app.container.qrGenerator.signChallenge(challenge!!, app.container.teacherSigner).toJson()

            val unlockOk = app.container.sessionManager.verifyChallengeResponseAndUnlock(responseJson)
            assertTrue(unlockOk is UnlockResult.Success)

            // Start a second session and try replaying the old challenge response
            assertTrue(app.container.sessionManager.verifyAndActivateQr(payload2.toJson(), null) is ActivationResult.Success)
            app.container.sessionManager.createUnlockChallenge()
            val replayRes = app.container.sessionManager.verifyChallengeResponseAndUnlock(responseJson)
            assertTrue(replayRes is UnlockResult.Error)
        }
    }

    @Test
    fun releaseModeIgnoresDebugActivationIntentExtras() {
        val intent = Intent().apply {
            putExtra(MainActivity.EXTRA_QR_BASE64, Base64.encodeToString("{}".toByteArray(), Base64.DEFAULT))
            putExtra(MainActivity.EXTRA_PUB_KEY_BASE64, "pub")
        }
        assertNotNull(MainActivity.extractDebugActivationExtras(intent, isDebug = true))
        assertNull(MainActivity.extractDebugActivationExtras(intent, isDebug = false))
    }
}
