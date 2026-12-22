package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        MemoryEntry::class,
        ConversationEntry::class,
        TaskEntry::class,
        ActivityLogEntry::class,
        IotNodeEntry::class,
        ReminderScheduleEntry::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class JavriesDatabase : RoomDatabase() {
    abstract fun javriesDao(): JavriesDao

    companion object {
        @Volatile
        private var INSTANCE: JavriesDatabase? = null

        fun getInstance(context: Context): JavriesDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JavriesDatabase::class.java,
                    "javries_offline_core.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also {
                    INSTANCE = it
                }
            }
        }
    }
}
