package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "memories")
data class MemoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val value: String,
    val category: String = "PERSONAL",
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "conversations")
data class ConversationEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "USER" or "JAVRIES"
    val message: String,
    val language: String = "EN",
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "tasks")
data class TaskEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val type: String = "TASK", // TASK, NOTE, GOAL, HABIT, REMINDER
    val isCompleted: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "activity_logs")
data class ActivityLogEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val module: String,
    val action: String,
    val status: String, // "OK", "OFFLINE", "PENDING", "BLOCKED", "ERROR"
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "iot_nodes")
data class IotNodeEntry(
    @PrimaryKey val nodeId: String,
    val name: String,
    val type: String, // LIGHT, FAN, RELAY, PLUG, SENSOR
    val channel: Int = 0,
    val isOn: Boolean = false,
    val endpointUrl: String = "",
    val reading: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "reminder_schedules")
data class ReminderScheduleEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val hour: Int,
    val minute: Int,
    val repeatDaily: Boolean = true,
    val enabled: Boolean = true,
    val timestamp: Long = System.currentTimeMillis(),
)
