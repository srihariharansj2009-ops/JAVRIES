package com.example.data.local

import kotlinx.coroutines.flow.Flow

class JavriesRepository(private val dao: JavriesDao) {
    val memories: Flow<List<MemoryEntry>> = dao.observeMemories()
    val conversations: Flow<List<ConversationEntry>> = dao.observeRecentConversations()
    val tasks: Flow<List<TaskEntry>> = dao.observeTasks()
    val logs: Flow<List<ActivityLogEntry>> = dao.observeLogs()
    val iotNodes: Flow<List<IotNodeEntry>> = dao.observeIotNodes()
    val schedules: Flow<List<ReminderScheduleEntry>> = dao.observeSchedules()

    suspend fun remember(key: String, value: String, category: String = "PERSONAL") {
        dao.insertMemory(MemoryEntry(key = key.trim(), value = value.trim(), category = category))
    }

    suspend fun searchMemories(query: String): List<MemoryEntry> = dao.searchMemories(query)

    suspend fun getRecentMemories(): List<MemoryEntry> = dao.getRecentMemories()

    suspend fun forget(keyword: String): Int = dao.deleteMemoriesMatching(keyword)

    suspend fun deleteMemoryById(id: Long) = dao.deleteMemoryById(id)

    suspend fun recordMessage(role: String, message: String, language: String) {
        dao.insertConversation(ConversationEntry(role = role, message = message, language = language))
    }

    suspend fun getLatestConversations(): List<ConversationEntry> =
        dao.getLatestConversations().reversed()

    suspend fun clearConversations() = dao.clearConversations()

    suspend fun addTask(title: String, type: String = "TASK") {
        dao.insertTask(TaskEntry(title = title.trim(), type = type.uppercase()))
    }

    suspend fun getActiveTasks(): List<TaskEntry> = dao.getActiveTasks()

    suspend fun completeTask(keyword: String): Int = dao.completeTaskMatching(keyword)

    suspend fun toggleTask(id: Long, done: Boolean) = dao.updateTaskCompletion(id, done)

    suspend fun deleteTask(id: Long) = dao.deleteTask(id)

    suspend fun log(module: String, action: String, status: String = "OK") {
        dao.insertLog(ActivityLogEntry(module = module, action = action, status = status))
    }

    suspend fun clearLogs() = dao.clearLogs()

    suspend fun seedIotNodesIfEmpty() {
        if (dao.getAllIotNodes().isEmpty()) {
            val defaults = listOf(
                IotNodeEntry("relay_1", "Relay CH-1 • Main Light", "LIGHT", channel = 1, isOn = false),
                IotNodeEntry("relay_2", "Relay CH-2 • Ceiling Fan", "FAN", channel = 2, isOn = false),
                IotNodeEntry("relay_3", "Relay CH-3 • Smart Plug", "PLUG", channel = 3, isOn = false),
                IotNodeEntry("relay_4", "Relay CH-4 • Aux Relay", "RELAY", channel = 4, isOn = false),
                IotNodeEntry("sensor_env", "Temp & Humidity Node", "SENSOR", channel = 5, reading = "Awaiting Arduino/Pi"),
                IotNodeEntry("sensor_door", "Door Contact Sensor", "SENSOR", channel = 6, reading = "Awaiting IoT link"),
            )
            defaults.forEach { dao.upsertIotNode(it) }
        }
    }

    suspend fun getAllIotNodes(): List<IotNodeEntry> = dao.getAllIotNodes()

    suspend fun setIotState(nodeId: String, isOn: Boolean) = dao.updateIotNodeState(nodeId, isOn)

    suspend fun setIotEndpoint(nodeId: String, url: String) = dao.updateIotNodeEndpoint(nodeId, url)

    suspend fun setIotReading(nodeId: String, reading: String) = dao.updateIotNodeReading(nodeId, reading)

    suspend fun addSchedule(label: String, hour: Int, minute: Int, repeatDaily: Boolean = true): Long =
        dao.insertSchedule(
            ReminderScheduleEntry(
                label = label.trim().ifBlank { "Daily Task Briefing" },
                hour = hour.coerceIn(0, 23),
                minute = minute.coerceIn(0, 59),
                repeatDaily = repeatDaily,
                enabled = true,
            )
        )

    suspend fun toggleSchedule(id: Long, enabled: Boolean) = dao.updateScheduleEnabled(id, enabled)

    suspend fun deleteSchedule(id: Long) = dao.deleteSchedule(id)
}
