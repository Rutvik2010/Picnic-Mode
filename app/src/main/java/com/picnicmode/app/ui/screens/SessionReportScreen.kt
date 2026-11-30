package com.picnicmode.app.ui.screens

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picnicmode.app.data.SessionReportEntity
import com.picnicmode.app.session.SessionPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SessionReportScreen(
    latestReport: SessionReportEntity?,
    allReports: List<SessionReportEntity>,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateFmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Session Report",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )

        val shown = latestReport ?: allReports.firstOrNull()
        if (shown != null) {
            ReportCard(report = shown, dateFmt = dateFmt, highlight = true)
        } else {
            Text("No session reports recorded yet.")
        }

        if (allReports.size > 1) {
            Text(
                text = "Previous Sessions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            allReports.drop(1).forEach { report ->
                ReportCard(report = report, dateFmt = dateFmt, highlight = false)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = onDone,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("report_done_btn"),
        ) {
            Text("Done")
        }
    }
}

@Composable
private fun ReportCard(
    report: SessionReportEntity,
    dateFmt: SimpleDateFormat,
    highlight: Boolean,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "${report.studentName} (${report.studentId})",
                style = if (highlight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            StatRow("Duration", SessionPolicy.formatDuration(report.durationMs))
            StatRow("Watchdog bounces", report.watchdogBounceCount.toString())
            StatRow("Photos taken", report.photosTakenCount.toString())
            StatRow("Clock tamper events", report.clockTamperCount.toString())
            StatRow("Ended", "${dateFmt.format(Date(report.actualUnlockTimeMs))} (${report.unlockReason})")
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}
