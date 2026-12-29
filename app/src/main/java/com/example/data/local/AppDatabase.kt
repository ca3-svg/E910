package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocalRawCaptureEntity::class,
        LocalRawChunkEntity::class,
        LocalPendingRecordEntity::class,
        LocalGattSnapshotEntity::class,
        LocalDiagnosticEventEntity::class,
        LocalDiagnosticReportEntity::class,
        LocalSyncCursorEntity::class,
        LocalImportedHashEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun localBufferDao(): LocalBufferDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "health_coach_local_buffer.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
