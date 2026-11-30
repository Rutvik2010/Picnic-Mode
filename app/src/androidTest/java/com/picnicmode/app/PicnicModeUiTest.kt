package com.picnicmode.app

import android.content.Context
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
import com.picnicmode.app.qr.QrDecoder
import com.picnicmode.app.session.ActivationResult
import com.picnicmode.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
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
            app.container.prefs.setUserRole(com.picnicmode.app.data.UserRole.UNSET)
            app.container.prefs.setOnboardingCompleted(false)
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
        composeRule.onNodeWithTag("student_school_code_input").assertIsDisplayed()
    }

    @Test
    fun teacherGeneratesSignedQrPasses() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("role_teacher_btn").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("teacher_pin_input").performTextInput("1234")
        composeRule.onNodeWithTag("teacher_pin_submit").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("generate_qrs_btn").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("generate_qrs_btn").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("generated_qr_card_STU-001").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("generated_qr_card_STU-001").assertIsDisplayed()
    }

    @Test
    fun studentActivationHomeButtonsWrongCodeAndUnlock() {
        val now = System.currentTimeMillis()
        val payload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Test Student"),
            schoolCode = "PICNIC-2026",
            startTimeMs = now,
            endTimeMs = now + 600_000L,
        ).first()

        // Render to QR bitmap and decode via ZXing to test full image-to-scanner pipeline
        val bitmap = app.container.qrGenerator.renderQrBitmap(payload.toJson())
        val decodedJson = QrDecoder.decodeBitmap(bitmap)
        assertNotNull(decodedJson)

        runBlocking {
            val res = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = decodedJson!!,
                schoolCode = "PICNIC-2026",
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
        composeRule.onNodeWithTag("unlock_code_input").performTextInput("WRONG-CODE")
        composeRule.onNodeWithTag("unlock_confirm_btn").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("unlock_error_text").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("unlock_error_text").assertIsDisplayed()

        // Replace with correct school code and verify unlock -> SessionReportScreen
        composeRule.onNodeWithTag("unlock_code_input").performTextReplacement("PICNIC-2026")
        composeRule.onNodeWithTag("unlock_confirm_btn").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("report_done_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("report_done_btn").assertIsDisplayed()
    }

    @Test
    fun autoUnlockAtEndTime() {
        val now = System.currentTimeMillis()
        val payload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Auto Unlock Student"),
            schoolCode = "PICNIC-2026",
            startTimeMs = now,
            endTimeMs = now + 2_500L,
        ).first()

        runBlocking {
            val res = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = payload.toJson(),
                schoolCode = "PICNIC-2026",
                selectedMusicPackage = null,
            )
            assertTrue(res is ActivationResult.Success)
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("picnic_btn_camera").fetchSemanticsNodes().isNotEmpty()
        }

        // Wait for the 2.5s session to auto-unlock
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("report_done_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("report_done_btn").assertIsDisplayed()
    }

    @Test
    fun rejectsTamperedExpiredAndReplayedQr() {
        val now = System.currentTimeMillis()
        val validPayload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Replay Student"),
            schoolCode = "PICNIC-2026",
            startTimeMs = now,
            endTimeMs = now + 60_000L,
        ).first()

        val expiredPayload = app.container.qrGenerator.generateSignedPayloads(
            studentNames = listOf("Expired Student"),
            schoolCode = "PICNIC-2026",
            startTimeMs = now - 120_000L,
            endTimeMs = now - 60_000L,
        ).first()

        runBlocking {
            val tampered = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = validPayload.copy(name = "Hacker").toJson(),
                schoolCode = "PICNIC-2026",
                selectedMusicPackage = null,
            )
            assertTrue(tampered is ActivationResult.Error)

            val expired = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = expiredPayload.toJson(),
                schoolCode = "PICNIC-2026",
                selectedMusicPackage = null,
            )
            assertTrue(expired is ActivationResult.Error)

            val firstUse = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = validPayload.toJson(),
                schoolCode = "PICNIC-2026",
                selectedMusicPackage = null,
            )
            assertTrue(firstUse is ActivationResult.Success)
            app.container.sessionManager.attemptUnlock("PICNIC-2026")

            val replay = app.container.sessionManager.verifyAndActivateQr(
                rawQrJson = validPayload.toJson(),
                schoolCode = "PICNIC-2026",
                selectedMusicPackage = null,
            )
            assertTrue(replay is ActivationResult.Error)
        }
    }

    @Test
    fun releaseModeIgnoresDebugActivationIntentExtras() {
        val intent = android.content.Intent().apply {
            putExtra(MainActivity.EXTRA_QR_BASE64, android.util.Base64.encodeToString("{}".toByteArray(), android.util.Base64.DEFAULT))
            putExtra(MainActivity.EXTRA_SCHOOL_CODE, "PICNIC-2026")
        }
        org.junit.Assert.assertNotNull(MainActivity.extractDebugActivationExtras(intent, isDebug = true))
        org.junit.Assert.assertNull(MainActivity.extractDebugActivationExtras(intent, isDebug = false))
    }
}
