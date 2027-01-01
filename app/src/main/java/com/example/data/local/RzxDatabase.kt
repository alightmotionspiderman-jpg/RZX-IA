package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        McpServerEntity::class,
        LatencyMetricEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class RzxDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun mcpDao(): McpDao
    abstract fun latencyDao(): LatencyDao

    companion object {
        @Volatile
        private var INSTANCE: RzxDatabase? = null

        fun getInstance(context: Context): RzxDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RzxDatabase::class.java,
                    "rzx_ia_database",
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
