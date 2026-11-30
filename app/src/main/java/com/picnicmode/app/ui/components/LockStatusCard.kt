package com.picnicmode.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picnicmode.app.lock.LockLayerStatus
import com.picnicmode.app.lock.LockStrength

@Composable
fun LockStatusCard(
    status: LockLayerStatus,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (status.strength) {
        LockStrength.FULL_LOCK_TASK -> MaterialTheme.colorScheme.primaryContainer
        LockStrength.STRONG_LAYERED -> MaterialTheme.colorScheme.secondaryContainer
        LockStrength.PARTIAL -> MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = status.summaryLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            LayerRow("1. Device Owner Lock Task", status.isDeviceOwner && status.isLockTaskActive)
            LayerRow("2. Custom Home Launcher", status.isDefaultHome)
            LayerRow(
                "3. Foreground Watchdog",
                status.isAccessibilityEnabled || status.isUsageStatsGranted,
            )
            LayerRow("4. Screen Pinning Fallback", status.isScreenPinningActive)
        }
    }
}

@Composable
private fun LayerRow(label: String, active: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = if (active) "ACTIVE" else "OFF",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}
