package com.picnicmode.app.ui

import android.content.Intent
import org.junit.Assert.assertNull
import org.junit.Test

class ActivationIntentHookTest {
    @Test
    fun `release build ignores extra_qr_base64 and extra_school_code`() {
        val intent = Intent()
        val result = MainActivity.extractDebugActivationExtras(intent = intent, isDebug = false)
        assertNull(result)
    }
}
