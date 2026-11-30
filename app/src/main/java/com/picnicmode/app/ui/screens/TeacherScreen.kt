package com.picnicmode.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.picnicmode.app.qr.GeneratedStudentQr
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TeacherScreen(
    hasPin: Boolean,
    isUnlocked: Boolean,
    errorMessage: String?,
    generatedQrs: List<GeneratedStudentQr>,
    isBusy: Boolean,
    onSetupPin: (String) -> Unit,
    onVerifyPin: (String) -> Unit,
    onGenerateQrs: (schoolCode: String, endTimeMs: Long, namesRaw: String, countRaw: String) -> Unit,
    onExportPng: suspend (GeneratedStudentQr) -> Uri,
    onExportPdf: suspend () -> Uri?,
    onSwitchRole: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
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
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onSwitchRole) {
                Text("Switch Role")
            }
        }
        return
    }

    var schoolCode by rememberSaveable { mutableStateOf("PICNIC-2026") }
    var durationHours by rememberSaveable { mutableIntStateOf(4) }
    var studentNames by rememberSaveable { mutableStateOf("Alice\nBob") }
    var studentCount by rememberSaveable { mutableStateOf("5") }
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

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
                text = "Teacher QR Generator",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onSwitchRole) {
                Text("Switch Role")
            }
        }

        OutlinedTextField(
            value = schoolCode,
            onValueChange = { schoolCode = it },
            label = { Text("School Unlock Code") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("teacher_school_code_input"),
        )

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
                onGenerateQrs(schoolCode, endTimeMs, studentNames, studentCount)
            },
            enabled = !isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("generate_qrs_btn"),
        ) {
            Text(if (isBusy) "Generating..." else "Generate Signed QRs")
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
                            context.startActivity(Intent.createChooser(share, "Export Picnic QRs PDF"))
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
