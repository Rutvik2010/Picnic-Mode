package com.picnicmode.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "used_nonces")
data class UsedNonceEntity(
    @PrimaryKey
    val nonce: String,
    val studentId: String,
    val usedAtWallMs: Long,
)

@Entity(tableName = "session_reports")
data class SessionReportEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val studentId: String,
    val studentName: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val actualUnlockTimeMs: Long,
    val durationMs: Long,
    val watchdogBounceCount: Int,
    val photosTakenCount: Int,
    val clockTamperCount: Int,
    val unlockReason: String,
)
