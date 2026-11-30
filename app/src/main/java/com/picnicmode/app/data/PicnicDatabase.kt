package com.picnicmode.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [UsedNonceEntity::class, SessionReportEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PicnicDatabase : RoomDatabase() {
    abstract fun picnicDao(): PicnicDao

    companion object {
        fun create(context: Context): PicnicDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                PicnicDatabase::class.java,
                "picnic_mode.db",
            ).build()
        }
    }
}
