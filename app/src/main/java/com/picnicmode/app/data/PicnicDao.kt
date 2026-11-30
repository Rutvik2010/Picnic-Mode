package com.picnicmode.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PicnicDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNonce(entity: UsedNonceEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM used_nonces WHERE nonce = :nonce)")
    suspend fun isNonceUsed(nonce: String): Boolean

    @Insert
    suspend fun insertReport(report: SessionReportEntity): Long

    @Query("SELECT * FROM session_reports ORDER BY actualUnlockTimeMs DESC")
    fun observeReports(): Flow<List<SessionReportEntity>>

    @Query("SELECT * FROM session_reports ORDER BY actualUnlockTimeMs DESC LIMIT 1")
    fun observeLatestReport(): Flow<SessionReportEntity?>
}
