package com.picnicmode.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.picnicmode.app.lock.LockLayerStatus
import com.picnicmode.app.lock.MusicAppOption
import com.picnicmode.app.qr.QrDecoder
import com.picnicmode.app.ui.components.LockStatusCard
import java.util.concurrent.Executors

@Composable
fun StudentActivationScreen(
    lockStatus: LockLayerStatus,
    installedMusicApps: List<MusicAppOption>,
    selectedMusicPackage: String?,
    errorMessage: String?,
    isBusy: Boolean,
    hasPastReports: Boolean,
    onSelectMusicPackage: (String) -> Unit,
    onQrScanned: (rawJson: String, schoolCode: String, activity: Activity?) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenReports: () -> Unit,
    onSwitchRole: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var schoolCode by rememberSaveable { mutableStateOf("") }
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
                onQrScanned(decoded, schoolCode, activity)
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Activate Picnic Mode",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onSwitchRole) {
                Text("Switch Role")
            }
        }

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

        OutlinedTextField(
            value = schoolCode,
            onValueChange = { schoolCode = it },
            label = { Text("1. Enter School Code (e.g. PICNIC-2026)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("student_school_code_input"),
        )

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
            text = "3. Scan Teacher's QR Pass",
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
            QrCameraPreview(
                onCodeDetected = { raw ->
                    scannerActive = false
                    onQrScanned(raw, schoolCode, activity)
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
                enabled = !isBusy,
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
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Scan QR from Saved Image")
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun QrCameraPreview(
    onCodeDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    var handled by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener(
                    {
                        val provider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { imageAnalysis ->
                                imageAnalysis.setAnalyzer(executor) { imageProxy ->
                                    if (!handled) {
                                        val decoded = QrDecoder.decodeImageProxy(imageProxy)
                                        if (decoded != null) {
                                            handled = true
                                            ContextCompat.getMainExecutor(ctx).execute {
                                                onCodeDetected(decoded)
                                            }
                                        }
                                    }
                                    imageProxy.close()
                                }
                            }
                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        }
                    },
                    ContextCompat.getMainExecutor(ctx),
                )
                previewView
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
