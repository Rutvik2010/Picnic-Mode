package com.picnicmode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.picnicmode.app.crypto.PicnicCrypto
import com.picnicmode.app.qr.GeneratedStudentQr
import com.picnicmode.app.ui.components.QrCameraScanner
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TeacherScreen(
    hasPin: Boolean,
    isUnlocked: Boolean,
    errorMessage: String?,
    teacherPublicKeyText: String?,
    teacherPublicKeyQr: Bitmap?,
    generatedQrs: List<GeneratedStudentQr>,
    signedChallengeResponseQr: Bitmap?,
    isBusy: Boolean,
    onSetupPin: (String) -> Unit,
    onVerifyPin: (String) -> Unit,
    onValidateUnlockCode: (String) -> PicnicCrypto.UnlockCodeValidation,
    onEvaluateStrength: (String) -> PicnicCrypto.StrengthLevel,
    onGeneratePassphrase: () -> String,
    onGenerateQrs: (
        unlockCode: String,
        useChallengeResponseOnly: Boolean,
        endTimeMs: Long,
        namesRaw: String,
        countRaw: String,
    ) -> Unit,
    onSignStudentChallenge: (String) -> Unit,
    onClearSignedChallenge: () -> Unit,
    onExportPng: suspend (GeneratedStudentQr) -> Uri,
    onExportPdf: suspend () -> Uri?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    if (!isUnlocked) {
        var pinInput by rememberSaveable { mutableStateOf("") }
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (hasPin) "Enter Teacher PIN" else "Set Teacher PIN",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (hasPin) {
                    "Unlock teacher tools to generate student QR passes."
                } else {
                    "Create a 4+ digit PIN to protect teacher mode."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = pinInput,
                onValueChange = { pinInput = it },
                label = { Text("Teacher PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("teacher_pin_input"),
            )
            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = errorMessage, color = MaterialTheme.colorScheme.error)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { if (hasPin) onVerifyPin(pinInput) else onSetupPin(pinInput) },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("teacher_pin_submit"),
            ) {
                Text(if (hasPin) "Unlock" else "Save PIN")
            }
        }
        return
    }

    var unlockCode by rememberSaveable { mutableStateOf("") }
    var useChallengeResponseOnly by rememberSaveable { mutableStateOf(false) }
    var durationHours by rememberSaveable { mutableIntStateOf(4) }
    var studentNames by rememberSaveable { mutableStateOf("Alice\nBob") }
    var studentCount by rememberSaveable { mutableStateOf("5") }
    var showPublicKeyQr by rememberSaveable { mutableStateOf(false) }
    var scanningChallenge by rememberSaveable { mutableStateOf(false) }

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
        if (granted) scanningChallenge = true
    }

    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Teacher QR Generator",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        if (teacherPublicKeyQr != null || teacherPublicKeyText != null) {
            OutlinedButton(
                onClick = { showPublicKeyQr = !showPublicKeyQr },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("toggle_teacher_pubkey_btn"),
            ) {
                Text(
                    if (showPublicKeyQr) {
                        "Hide Teacher Public Key"
                    } else {
                        "Show Teacher Public Key (Text & QR for TEACHER_PUBLIC_KEY_BASE64)"
                    },
                )
            }
            if (showPublicKeyQr) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Paste into gradle.properties as TEACHER_PUBLIC_KEY_BASE64:",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (teacherPublicKeyText != null) {
                            SelectionContainer {
                                Text(
                                    text = teacherPublicKeyText,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.testTag("teacher_pubkey_text"),
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(teacherPublicKeyText))
                                    Toast.makeText(context, "Public key copied", Toast.LENGTH_SHORT).show()
                                },
                            ) {
                                Text("Copy Public Key")
                            }
                        }
                        if (teacherPublicKeyQr != null) {
                            Image(
                                bitmap = teacherPublicKeyQr.asImageBitmap(),
                                contentDescription = "Teacher Public Key QR",
                                modifier = Modifier.size(200.dp),
                            )
                        }
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Checkbox(
                checked = useChallengeResponseOnly,
                onCheckedChange = { useChallengeResponseOnly = it },
            )
            Text(
                text = "Mode B: Challenge-Response unlock only (no unlock hash in QR)",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        if (!useChallengeResponseOnly) {
            val validation = onValidateUnlockCode(unlockCode)
            val strength = onEvaluateStrength(unlockCode)

            OutlinedTextField(
                value = unlockCode,
                onValueChange = { unlockCode = it },
                label = { Text("School Unlock Code (min 4 chars)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("teacher_unlock_code_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Strength: ${strength.label}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("unlock_strength_label"),
                )
                TextButton(
                    onClick = { unlockCode = onGeneratePassphrase() },
                    modifier = Modifier.testTag("generate_passphrase_btn"),
                ) {
                    Text("Generate 4-Word Passphrase")
                }
            }

            LinearProgressIndicator(
                progress = { strength.score },
                modifier = Modifier.fillMaxWidth(),
            )

            if (unlockCode.isNotEmpty() && !validation.isValid && validation.errorMessage != null) {
                Text(
                    text = validation.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("teacher_code_validation_error"),
                )
            }
        }

        Text(text = "Session Duration", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(1, 2, 4, 6, 8).forEach { hrs ->
                FilterChip(
                    selected = durationHours == hrs,
                    onClick = { durationHours = hrs },
                    label = { Text("${hrs}h") },
                )
            }
        }

        OutlinedTextField(
            value = studentNames,
            onValueChange = { studentNames = it },
            label = { Text("Student Names (comma or newline; leave blank to use count)") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("teacher_names_input"),
        )

        OutlinedTextField(
            value = studentCount,
            onValueChange = { studentCount = it },
            label = { Text("Or Student Count (1-100)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (errorMessage != null) {
            Text(text = errorMessage, color = MaterialTheme.colorScheme.error)
        }

        Button(
            onClick = {
                val endTimeMs = System.currentTimeMillis() + durationHours * 3_600_000L
                onGenerateQrs(unlockCode, useChallengeResponseOnly, endTimeMs, studentNames, studentCount)
            },
            enabled = !isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("generate_qrs_btn"),
        ) {
            Text(if (isBusy) "Generating..." else "Generate Signed QRs")
        }

        OutlinedButton(
            onClick = {
                onClearSignedChallenge()
                if (hasCameraPermission) {
                    scanningChallenge = !scanningChallenge
                } else {
                    cameraPermLauncher.launch(Manifest.permission.CAMERA)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (scanningChallenge) "Close Challenge Scanner" else "Scan Student Challenge QR (Mode B Unlock)")
        }

        if (scanningChallenge && hasCameraPermission) {
            QrCameraScanner(
                onCodeDetected = { raw ->
                    scanningChallenge = false
                    onSignStudentChallenge(raw)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
            )
        }

        if (signedChallengeResponseQr != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Signed Response QR (Student scans this to unlock)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Image(
                        bitmap = signedChallengeResponseQr.asImageBitmap(),
                        contentDescription = "Signed Response QR",
                        modifier = Modifier.size(220.dp),
                    )
                }
            }
        }

        if (generatedQrs.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val uri = onExportPdf()
                        if (uri != null) {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Export Snapshot QRs PDF"))
                        } else {
                            Toast.makeText(context, "Nothing to export", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Export All (${generatedQrs.size}) to Printable PDF")
            }

            generatedQrs.forEach { item ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generated_qr_card_${item.payload.studentId}"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${item.payload.name} (${item.payload.studentId})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Ends: ${dateFmt.format(Date(item.payload.endTime))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Image(
                            bitmap = item.bitmap.asImageBitmap(),
                            contentDescription = "QR for ${item.payload.name}",
                            modifier = Modifier.size(220.dp),
                        )
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val uri = onExportPng(item)
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share QR PNG"))
                                }
                            },
                        ) {
                            Text("Export PNG")
                        }
                    }
                }
            }
        }
    }
}
