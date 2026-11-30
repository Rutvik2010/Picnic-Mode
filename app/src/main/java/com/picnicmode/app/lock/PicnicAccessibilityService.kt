package com.picnicmode.app.lock

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.picnicmode.app.PicnicModeApplication
import com.picnicmode.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class PicnicAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastBounceElapsedMs: Long = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return

        val app = application as? PicnicModeApplication ?: return
        val container = app.container

        serviceScope.launch {
            val session = container.prefs.activeSession.first()
            if (!session.isActive) return@launch

            val allowed = container.sessionManager.getAllowedPackages()
            if (pkg in allowed || pkg == "android") {
                return@launch
            }

            val now = SystemClock.elapsedRealtime()
            if (now - lastBounceElapsedMs >= BOUNCE_DEBOUNCE_MS) {
                lastBounceElapsedMs = now
                container.sessionManager.recordWatchdogBounce()
            }

            val launchIntent = Intent(this@PicnicAccessibilityService, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            startActivity(launchIntent)
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val BOUNCE_DEBOUNCE_MS = 1500L
    }
}
