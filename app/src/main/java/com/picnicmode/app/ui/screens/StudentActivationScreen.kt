package com.picnicmode.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.picnicmode.app.lock.LockLayerStatus
import com.picnicmode.app.lock.MusicAppOption
import com.picnicmode.app.qr.QrDecoder
import com.picnicmode.app.ui.components.LockStatusCard
import com.picnicmode.app.ui.components.QrCameraScanner

@Composable
fun StudentActivationScreen(
    lockStatus: LockLayerStatus,
    pinnedTeacherPublicKey: String?,
    installedMusicApps: List<MusicAppOption>,
    selectedMusicPackage: String?,
    errorMessage: String?,
    isBusy: Boolean,
    hasPastReports: Boolean,
    onSelectMusicPackage: (String) -> Unit,
    onQrScanned: (rawJson: String, activity: Activity?) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenReports: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var scannerActive by rememberSaveable { mutableStateOf(false) }
    var localDecodeError by remember { mutableStateOf<String?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        if (granted) scannerActive = true
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            localDecodeError = null
            val bitmap = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(context.contentResolver, uri),
                    ) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
            }.getOrNull()

            val decoded = bitmap?.let { QrDecoder.decodeBitmap(it) }
            if (decoded != null) {
                onQrScanned(decoded, activity)
            } else {
                localDecodeError = "Could not find a valid QR code in that image."
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Activate Snapshot",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        LockStatusCard(status = lockStatus)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onOpenPermissions,
                modifier = Modifier.weight(1f),
            ) {
                Text("Permissions")
            }
            if (hasPastReports) {
                OutlinedButton(
                    onClick = onOpenReports,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Past Reports")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "1. Pinned School Public Key",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (pinnedTeacherPublicKey != null) {
                        "Pinned in APK (${pinnedTeacherPublicKey.take(18)}…)"
                    } else {
                        "Missing TEACHER_PUBLIC_KEY_BASE64 in build."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pinnedTeacherPublicKey != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.testTag("pinned_key_status"),
                )
            }
        }

        Text(
            text = "2. Choose Allowed Music App",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        if (installedMusicApps.isEmpty()) {
            Text(
                text = "No music app detected (default system music intent will be used).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val currentPkg = selectedMusicPackage ?: installedMusicApps.first().packageName
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                installedMusicApps.forEach { app ->
                    FilterChip(
                        selected = currentPkg == app.packageName,
                        onClick = { onSelectMusicPackage(app.packageName) },
                        label = { Text(app.displayName) },
                    )
                }
            }
        }

        Text(
            text = "3. Scan Signed Student QR Pass",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )

        val shownError = localDecodeError ?: errorMessage
        if (shownError != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("student_error_banner"),
            ) {
                Text(
                    text = shownError,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (scannerActive && hasCameraPermission) {
            QrCameraScanner(
                onCodeDetected = { raw ->
                    scannerActive = false
                    onQrScanned(raw, activity)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
            )
            OutlinedButton(
                onClick = { scannerActive = false },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Stop Camera")
            }
        } else {
            Button(
                onClick = {
                    if (hasCameraPermission) {
                        scannerActive = true
                    } else {
                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                enabled = !isBusy && pinnedTeacherPublicKey != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("start_qr_scan_btn"),
            ) {
                Text("Open QR Camera Scanner")
            }
        }

        OutlinedButton(
            onClick = { pickImageLauncher.launch("image/*") },
            enabled = !isBusy && pinnedTeacherPublicKey != null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Scan Pass from Saved Image")
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
