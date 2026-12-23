package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface JavriesDao {
    // Memories (E - Enhanced Memory & Z - Offline Memory)
    @Query("SELECT * FROM memories ORDER BY timestamp DESC")
    fun observeMemories(): Flow<List<MemoryEntry>>

    @Query("SELECT * FROM memories WHERE LOWER(`key`) LIKE '%' || LOWER(:query) || '%' OR LOWER(value) LIKE '%' || LOWER(:query) || '%' ORDER BY timestamp DESC")
    suspend fun searchMemories(query: String): List<MemoryEntry>

    @Query("SELECT * FROM memories ORDER BY timestamp DESC LIMIT 20")
    suspend fun getRecentMemories(): List<MemoryEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(entry: MemoryEntry)

    @Query("DELETE FROM memories WHERE LOWER(`key`) LIKE '%' || LOWER(:keyword) || '%' OR LOWER(value) LIKE '%' || LOWER(:keyword) || '%'")
    suspend fun deleteMemoriesMatching(keyword: String): Int

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteMemoryById(id: Long)

    // Conversations
    @Query("SELECT * FROM conversations ORDER BY timestamp DESC LIMIT 40")
    fun observeRecentConversations(): Flow<List<ConversationEntry>>

    @Query("SELECT * FROM conversations ORDER BY timestamp DESC LIMIT 12")
    suspend fun getLatestConversations(): List<ConversationEntry>

    @Insert
    suspend fun insertConversation(entry: ConversationEntry)

    @Query("DELETE FROM conversations")
    suspend fun clearConversations()

    // Tasks, Notes, Goals, Habits (J & Y)
    @Query("SELECT * FROM tasks ORDER BY isCompleted ASC, timestamp DESC")
    fun observeTasks(): Flow<List<TaskEntry>>

    @Query("SELECT * FROM tasks WHERE isCompleted = 0 ORDER BY timestamp DESC LIMIT 15")
    suspend fun getActiveTasks(): List<TaskEntry>

    @Insert
    suspend fun insertTask(entry: TaskEntry)

    @Query("UPDATE tasks SET isCompleted = :done WHERE id = :id")
    suspend fun updateTaskCompletion(id: Long, done: Boolean)

    @Query("UPDATE tasks SET isCompleted = 1 WHERE LOWER(title) LIKE '%' || LOWER(:keyword) || '%'")
    suspend fun completeTaskMatching(keyword: String): Int

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteTask(id: Long)

    // Activity & Security Logs (S5)
    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC LIMIT 60")
    fun observeLogs(): Flow<List<ActivityLogEntry>>

    @Insert
    suspend fun insertLog(entry: ActivityLogEntry)

    @Query("DELETE FROM activity_logs")
    suspend fun clearLogs()

    // IoT & 4-Channel Relay Nodes (H & R)
    @Query("SELECT * FROM iot_nodes ORDER BY channel ASC, nodeId ASC")
    fun observeIotNodes(): Flow<List<IotNodeEntry>>

    @Query("SELECT * FROM iot_nodes")
    suspend fun getAllIotNodes(): List<IotNodeEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIotNode(node: IotNodeEntry)

    @Query("UPDATE iot_nodes SET isOn = :isOn, updatedAt = :timestamp WHERE nodeId = :nodeId")
    suspend fun updateIotNodeState(nodeId: String, isOn: Boolean, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE iot_nodes SET endpointUrl = :url, updatedAt = :timestamp WHERE nodeId = :nodeId")
    suspend fun updateIotNodeEndpoint(nodeId: String, url: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE iot_nodes SET reading = :reading, updatedAt = :timestamp WHERE nodeId = :nodeId")
    suspend fun updateIotNodeReading(nodeId: String, reading: String, timestamp: Long = System.currentTimeMillis())

    // Scheduled Call-Style Task Briefings
    @Query("SELECT * FROM reminder_schedules ORDER BY hour ASC, minute ASC")
    fun observeSchedules(): Flow<List<ReminderScheduleEntry>>

    @Query("SELECT * FROM reminder_schedules WHERE enabled = 1")
    suspend fun getEnabledSchedules(): List<ReminderScheduleEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(entry: ReminderScheduleEntry): Long

    @Query("UPDATE reminder_schedules SET enabled = :enabled WHERE id = :id")
    suspend fun updateScheduleEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM reminder_schedules WHERE id = :id")
    suspend fun deleteSchedule(id: Long)
}
