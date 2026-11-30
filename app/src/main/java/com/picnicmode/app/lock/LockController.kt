package com.picnicmode.app.lock

import android.app.Activity
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

enum class LockStrength {
    FULL_LOCK_TASK, // Only when Device Owner + Lock Task is active
    STRONG_LAYERED, // Custom Home + Watchdog (Accessibility / UsageStats)
    PARTIAL,        // Missing key layers
}

data class LockLayerStatus(
    val isDeviceOwner: Boolean,
    val isLockTaskActive: Boolean,
    val isScreenPinningActive: Boolean,
    val isDefaultHome: Boolean,
    val isAccessibilityEnabled: Boolean,
    val isUsageStatsGranted: Boolean,
    val isBatteryOptimizationIgnored: Boolean,
) {
    val strength: LockStrength
        get() = when {
            isDeviceOwner && isLockTaskActive -> LockStrength.FULL_LOCK_TASK
            isDefaultHome && (isAccessibilityEnabled || isUsageStatsGranted) -> LockStrength.STRONG_LAYERED
            else -> LockStrength.PARTIAL
        }

    val summaryLabel: String
        get() = when (strength) {
            LockStrength.FULL_LOCK_TASK -> "Restricted and Supervised (Device Owner Lock Task)"
            LockStrength.STRONG_LAYERED -> "Restricted and Supervised (Launcher + Watchdog — Not Device Owner)"
            LockStrength.PARTIAL -> "Partial Restriction (Some layers disabled — easily bypassed)"
        }
}

class LockController(
    private val context: Context,
    private val packageResolver: PackageResolver,
) {
    private val dpm: DevicePolicyManager =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val am: ActivityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    fun inspectStatus(): LockLayerStatus {
        val isDeviceOwner = dpm.isDeviceOwnerApp(context.packageName)
        val lockTaskState = am.lockTaskModeState
        val isLockTaskActive = lockTaskState == ActivityManager.LOCK_TASK_MODE_LOCKED
        val isScreenPinningActive = lockTaskState == ActivityManager.LOCK_TASK_MODE_PINNED
        return LockLayerStatus(
            isDeviceOwner = isDeviceOwner,
            isLockTaskActive = isLockTaskActive,
            isScreenPinningActive = isScreenPinningActive,
            isDefaultHome = isDefaultHome(),
            isAccessibilityEnabled = isAccessibilityEnabled(),
            isUsageStatsGranted = isUsageStatsGranted(),
            isBatteryOptimizationIgnored = isBatteryOptimizationIgnored(),
        )
    }

    fun applyLockLayers(
        activity: Activity?,
        selectedMusicPackage: String?,
    ) {
        val admin = PicnicDeviceAdminReceiver.componentName(context)
        if (dpm.isDeviceOwnerApp(context.packageName)) {
            val allowed = packageResolver.buildAllowedPackages(selectedMusicPackage).toTypedArray()
            dpm.setLockTaskPackages(admin, allowed)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
            }
            runCatching { dpm.setStatusBarDisabled(admin, true) }
            runCatching { dpm.setKeyguardDisabled(admin, true) }
            activity?.let { runCatching { it.startLockTask() } }
        } else {
            // Layer 4 fallback: prompt screen pinning if not already pinned
            if (activity != null && am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) {
                runCatching { activity.startLockTask() }
            }
        }
    }

    fun releaseLockLayers(activity: Activity?) {
        val admin = PicnicDeviceAdminReceiver.componentName(context)
        if (dpm.isDeviceOwnerApp(context.packageName)) {
            runCatching { dpm.setStatusBarDisabled(admin, false) }
            runCatching { dpm.setKeyguardDisabled(admin, false) }
            runCatching { dpm.setLockTaskPackages(admin, emptyArray()) }
        }
        activity?.let { runCatching { it.stopLockTask() } }
    }

    fun isDefaultHome(): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.resolveActivity(
                homeIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return info?.activityInfo?.packageName == context.packageName
    }

    fun isAccessibilityEnabled(): Boolean {
        val expectedComponent = ComponentName(context, PicnicAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { it.equals(expectedComponent, ignoreCase = true) }
    }

    fun isUsageStatsGranted(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isBatteryOptimizationIgnored(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }
}
