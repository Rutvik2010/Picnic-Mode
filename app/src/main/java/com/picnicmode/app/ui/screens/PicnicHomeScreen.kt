package com.picnicmode.app.ui.screens

import android.app.Activity
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picnicmode.app.data.ActiveSessionState
import com.picnicmode.app.lock.LockLayerStatus
import com.picnicmode.app.session.SessionPolicy
import com.picnicmode.app.ui.components.LockStatusCard

@Composable
fun PicnicHomeScreen(
    session: ActiveSessionState,
    remainingMs: Long,
    lockStatus: LockLayerStatus,
    unlockError: String?,
    isBusy: Boolean,
    onLaunchCamera: () -> Unit,
    onLaunchGallery: () -> Unit,
    onLaunchMusic: () -> Unit,
    onRequestPinning: () -> Unit,
    onAttemptUnlock: (schoolCode: String, activity: Activity?) -> Unit,
    onClearUnlockError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Block hardware/gesture Back button during active Picnic Mode
    BackHandler(enabled = true) { }

    val context = LocalContext.current
    val activity = context as? Activity
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var showUnlockDialog by rememberSaveable { mutableStateOf(false) }
    var unlockCodeInput by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Picnic Mode • ${session.studentName}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )

        Text(
            text = SessionPolicy.formatDuration(remainingMs),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("picnic_countdown"),
        )

        if (session.clockTamperDetected) {
            Text(
                text = "Clock tampering detected — using monotonic timer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PicnicAppButton(
                    label = "Camera",
                    icon = Icons.Default.CameraAlt,
                    onClick = onLaunchCamera,
                    modifier = Modifier
                        .weight(1f)
                        .height(110.dp)
                        .testTag("picnic_btn_camera"),
                )
                PicnicAppButton(
                    label = "Gallery",
                    icon = Icons.Default.PhotoLibrary,
                    onClick = onLaunchGallery,
                    modifier = Modifier
                        .weight(1f)
                        .height(110.dp)
                        .testTag("picnic_btn_gallery"),
                )
                PicnicAppButton(
                    label = "Music",
                    icon = Icons.Default.MusicNote,
                    onClick = onLaunchMusic,
                    modifier = Modifier
                        .weight(1f)
                        .height(110.dp)
                        .testTag("picnic_btn_music"),
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PicnicAppButton(
                    label = "Camera",
                    icon = Icons.Default.CameraAlt,
                    onClick = onLaunchCamera,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                        .testTag("picnic_btn_camera"),
                )
                PicnicAppButton(
                    label = "Gallery",
                    icon = Icons.Default.PhotoLibrary,
                    onClick = onLaunchGallery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                        .testTag("picnic_btn_gallery"),
                )
                PicnicAppButton(
                    label = "Music",
                    icon = Icons.Default.MusicNote,
                    onClick = onLaunchMusic,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                        .testTag("picnic_btn_music"),
                )
            }
        }

        LockStatusCard(status = lockStatus)

        if (!lockStatus.isDeviceOwner && !lockStatus.isScreenPinningActive) {
            OutlinedButton(
                onClick = onRequestPinning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Enable Screen Pinning (Fallback Lock)")
            }
        }

        Spacer(modifier = Modifier.weight(1f, fill = false))

        OutlinedButton(
            onClick = {
                onClearUnlockError()
                unlockCodeInput = ""
                showUnlockDialog = true
            },
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("exit_picnic_btn"),
        ) {
            Icon(Icons.Default.LockOpen, contentDescription = null)
            Spacer(modifier = Modifier.padding(4.dp))
            Text("Exit Picnic Mode")
        }
    }

    if (showUnlockDialog) {
        AlertDialog(
            onDismissRequest = { showUnlockDialog = false },
            title = { Text("Exit Picnic Mode") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter the school unlock code to end Picnic Mode early.")
                    OutlinedTextField(
                        value = unlockCodeInput,
                        onValueChange = { unlockCodeInput = it },
                        label = { Text("School Code") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unlock_code_input"),
                    )
                    if (unlockError != null) {
                        Text(
                            text = unlockError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("unlock_error_text"),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onAttemptUnlock(unlockCodeInput, activity) },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("unlock_confirm_btn"),
                ) {
                    Text("Unlock")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnlockDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun PicnicAppButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(32.dp),
        )
        Spacer(modifier = Modifier.padding(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}
