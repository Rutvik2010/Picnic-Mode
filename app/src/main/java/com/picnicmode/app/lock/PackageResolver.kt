package com.picnicmode.app.lock

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

data class MusicAppOption(
    val packageName: String,
    val displayName: String,
)

class PackageResolver(private val context: Context) {
    private val pm: PackageManager = context.packageManager

    fun resolveInstalledMusicApps(): List<MusicAppOption> {
        val result = linkedMapOf<String, MusicAppOption>()

        val knownMusicApps = listOf(
            "com.spotify.music" to "Spotify",
            "com.apple.android.music" to "Apple Music",
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "com.amazon.mp3" to "Amazon Music",
        )

        for ((pkg, label) in knownMusicApps) {
            if (isPackageInstalled(pkg)) {
                result[pkg] = MusicAppOption(pkg, label)
            }
        }

        // Also discover default/installed music apps via CATEGORY_APP_MUSIC and ACTION_MUSIC_PLAYER
        @Suppress("DEPRECATION")
        val legacyMusicAction = MediaStore.INTENT_ACTION_MUSIC_PLAYER
        val musicIntents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
            Intent(legacyMusicAction),
        )
        for (intent in musicIntents) {
            for (resolveInfo in queryActivities(intent)) {
                val pkg = resolveInfo.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                if (!result.containsKey(pkg)) {
                    val label = resolveInfo.loadLabel(pm).toString().ifBlank { pkg }
                    result[pkg] = MusicAppOption(pkg, label)
                }
            }
        }

        return result.values.toList()
    }

    fun resolveCameraPackages(): Set<String> {
        val pkgs = mutableSetOf<String>()
        val captureIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        queryActivities(captureIntent).mapNotNullTo(pkgs) { it.activityInfo?.packageName }
        resolveDefaultActivity(captureIntent)?.let { pkgs.add(it) }
        return pkgs
    }

    fun resolveGalleryPackages(): Set<String> {
        val pkgs = mutableSetOf<String>()
        val viewIntent = Intent(Intent.ACTION_VIEW).setType("image/*")
        val pickIntent = Intent(Intent.ACTION_PICK).setType("image/*")
        for (intent in listOf(viewIntent, pickIntent)) {
            queryActivities(intent).mapNotNullTo(pkgs) { it.activityInfo?.packageName }
            resolveDefaultActivity(intent)?.let { pkgs.add(it) }
        }
        return pkgs
    }

    fun resolveDialerAndEmergencyPackages(): Set<String> {
        val pkgs = mutableSetOf(
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.emergency",
        )
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        telecom?.defaultDialerPackage?.let { pkgs.add(it) }

        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))
        val emergencyIntent = Intent("android.intent.action.CALL_EMERGENCY", Uri.parse("tel:911"))
        for (intent in listOf(dialIntent, emergencyIntent)) {
            queryActivities(intent).mapNotNullTo(pkgs) { it.activityInfo?.packageName }
            resolveDefaultActivity(intent)?.let { pkgs.add(it) }
        }
        return pkgs
    }

    fun resolveInputMethodPackages(): Set<String> {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        return imm?.enabledInputMethodList?.mapTo(mutableSetOf()) { it.packageName } ?: emptySet()
    }

    fun buildAllowedPackages(selectedMusicPackage: String?): Set<String> {
        val allowed = mutableSetOf(
            context.packageName,
            "com.android.systemui",
        )
        allowed.addAll(resolveCameraPackages())
        allowed.addAll(resolveGalleryPackages())
        allowed.addAll(resolveDialerAndEmergencyPackages())
        allowed.addAll(resolveInputMethodPackages())
        if (!selectedMusicPackage.isNullOrBlank()) {
            allowed.add(selectedMusicPackage)
        } else {
            resolveInstalledMusicApps().firstOrNull()?.let { allowed.add(it.packageName) }
        }
        return allowed
    }

    fun buildLaunchCameraIntent(): Intent? {
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(pm) != null) return intent
        val pkg = resolveCameraPackages().firstOrNull() ?: return null
        return pm.getLaunchIntentForPackage(pkg)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    fun buildLaunchGalleryIntent(): Intent? {
        val galleryPkg = resolveGalleryPackages().firstOrNull { it != context.packageName }
        if (galleryPkg != null) {
            pm.getLaunchIntentForPackage(galleryPkg)?.let {
                return it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildLaunchMusicIntent(selectedMusicPackage: String?): Intent? {
        if (!selectedMusicPackage.isNullOrBlank()) {
            pm.getLaunchIntentForPackage(selectedMusicPackage)?.let {
                return it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val fallbackPkg = resolveInstalledMusicApps().firstOrNull()?.packageName
        if (fallbackPkg != null) {
            pm.getLaunchIntentForPackage(fallbackPkg)?.let {
                return it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_MUSIC)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun queryActivities(intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }

    private fun resolveDefaultActivity(intent: Intent): String? {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return info?.activityInfo?.packageName
    }
}
