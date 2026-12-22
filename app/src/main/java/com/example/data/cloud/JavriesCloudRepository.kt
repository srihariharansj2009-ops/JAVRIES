package com.example.data.cloud

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

private val VALID_TASK_TYPES = setOf("TASK", "NOTE", "GOAL", "HABIT", "REMINDER")
private val VALID_LOG_STATUSES = setOf("OK", "OFFLINE", "PENDING", "BLOCKED", "ERROR")
private val VALID_IOT_TYPES = setOf("LIGHT", "FAN", "PLUG", "RELAY", "SENSOR")

class JavriesCloudRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) { "User must be signed in with Google before accessing cloud storage." }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> observeSubcollection(
        uid: String,
        subcollection: String,
        query: Query,
        mapper: (List<DocumentSnapshot>) -> List<T>,
    ): Flow<List<T>> = flow {
        val path = "users/$uid/$subcollection"
        emitAll(
            query.snapshots()
                .map { snapshot -> mapper(snapshot.documents) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: (error as? Exception)
                    if (root != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(root, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMemories(uid: String): Flow<List<CloudMemory>> = observeSubcollection(
        uid = uid,
        subcollection = "memories",
        query = userDoc(uid).collection("memories").orderBy("updatedAt", Query.Direction.DESCENDING),
        mapper = { docs ->
            docs.mapNotNull { it.toObject(CloudMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        },
    )

    fun observeTasks(uid: String): Flow<List<CloudTask>> = observeSubcollection(
        uid = uid,
        subcollection = "tasks",
        query = userDoc(uid).collection("tasks").orderBy("updatedAt", Query.Direction.DESCENDING),
        mapper = { docs ->
            docs.mapNotNull { it.toObject(CloudTask::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        },
    )

    fun observeIotNodes(uid: String): Flow<List<CloudIotNode>> = observeSubcollection(
        uid = uid,
        subcollection = "iot_nodes",
        query = userDoc(uid).collection("iot_nodes").orderBy("channel", Query.Direction.ASCENDING),
        mapper = { docs ->
            docs.mapNotNull { it.toObject(CloudIotNode::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        },
    )

    fun observeLogs(uid: String): Flow<List<CloudActivityLog>> = observeSubcollection(
        uid = uid,
        subcollection = "activity_logs",
        query = userDoc(uid).collection("activity_logs").orderBy("createdAt", Query.Direction.DESCENDING).limit(60),
        mapper = { docs ->
            docs.mapNotNull { it.toObject(CloudActivityLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        },
    )

    fun observeConversations(uid: String): Flow<List<CloudConversation>> = observeSubcollection(
        uid = uid,
        subcollection = "conversations",
        query = userDoc(uid).collection("conversations").orderBy("createdAt", Query.Direction.DESCENDING).limit(40),
        mapper = { docs ->
            docs.mapNotNull { it.toObject(CloudConversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        },
    )

    fun observeSchedules(uid: String): Flow<List<CloudSchedule>> = observeSubcollection(
        uid = uid,
        subcollection = "schedules",
        query = userDoc(uid).collection("schedules").orderBy("hour", Query.Direction.ASCENDING),
        mapper = { docs ->
            docs.mapNotNull { it.toObject(CloudSchedule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        },
    )

    suspend fun saveMemory(key: String, value: String, category: String = "PERSONAL"): Result<Unit> {
        var docPath = "users/unauthenticated/memories"
        return try {
            val uid = requireUserId()
            val cleanKey = key.trim().ifBlank { "Memory" }.take(120)
            val cleanVal = value.trim().ifBlank { cleanKey }.take(2000)
            val cleanCat = category.trim().ifBlank { "PERSONAL" }.take(40)
            val docRef = userDoc(uid).collection("memories").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "key" to cleanKey,
                    "value" to cleanVal,
                    "category" to cleanCat,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> {
        var docPath = "users/unauthenticated/memories/$memoryId"
        return try {
            val uid = requireUserId()
            require(memoryId.isNotBlank()) { "Memory ID cannot be blank" }
            val docRef = userDoc(uid).collection("memories").document(memoryId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addTask(title: String, type: String = "TASK"): Result<Unit> {
        var docPath = "users/unauthenticated/tasks"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().ifBlank { "Untitled" }.take(500)
            val cleanType = type.uppercase().let { if (it in VALID_TASK_TYPES) it else "TASK" }
            val docRef = userDoc(uid).collection("tasks").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "title" to cleanTitle,
                    "type" to cleanType,
                    "completed" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateTaskCompleted(taskId: String, completed: Boolean): Result<Unit> {
        var docPath = "users/unauthenticated/tasks/$taskId"
        return try {
            val uid = requireUserId()
            require(taskId.isNotBlank()) { "Task ID cannot be blank" }
            val docRef = userDoc(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "completed" to completed,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordMessage(role: String, message: String, language: String): Result<Unit> {
        var docPath = "users/unauthenticated/conversations"
        return try {
            val uid = requireUserId()
            val cleanRole = if (role.equals("JAVRIES", true)) "JAVRIES" else "USER"
            val cleanLang = if (language.equals("TA", true)) "TA" else "EN"
            val cleanMsg = message.trim().ifBlank { return Result.success(Unit) }.take(4000)
            val docRef = userDoc(uid).collection("conversations").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "role" to cleanRole,
                    "message" to cleanMsg,
                    "language" to cleanLang,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun logActivity(module: String, action: String, status: String = "OK"): Result<Unit> {
        var docPath = "users/unauthenticated/activity_logs"
        return try {
            val uid = requireUserId()
            val cleanModule = module.trim().ifBlank { "CORE" }.take(32)
            val cleanAction = action.trim().ifBlank { "Event" }.take(500)
            val cleanStatus = status.uppercase().let { if (it in VALID_LOG_STATUSES) it else "OK" }
            val docRef = userDoc(uid).collection("activity_logs").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "module" to cleanModule,
                    "action" to cleanAction,
                    "status" to cleanStatus,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun seedDefaultIotNodesIfMissing(): Result<Unit> {
        var docPath = "users/unauthenticated/iot_nodes"
        return try {
            val uid = requireUserId()
            val col = userDoc(uid).collection("iot_nodes")
            docPath = col.path
            val existing = col.get().await()
            if (!existing.isEmpty) return Result.success(Unit)
            val defaults = listOf(
                Triple("relay_1", "Relay CH-1 • Main Light", "LIGHT" to 1L),
                Triple("relay_2", "Relay CH-2 • Ceiling Fan", "FAN" to 2L),
                Triple("relay_3", "Relay CH-3 • Smart Plug", "PLUG" to 3L),
                Triple("relay_4", "Relay CH-4 • Aux Relay", "RELAY" to 4L),
                Triple("sensor_env", "Temp & Humidity Node", "SENSOR" to 5L),
                Triple("sensor_door", "Door Contact Sensor", "SENSOR" to 6L),
            )
            defaults.forEach { (nodeId, name, typeChannel) ->
                val (type, channel) = typeChannel
                val safeType = if (type in VALID_IOT_TYPES) type else "RELAY"
                val reading = when (nodeId) {
                    "sensor_env" -> "Awaiting Arduino/Pi"
                    "sensor_door" -> "Awaiting IoT link"
                    else -> ""
                }
                col.document(nodeId).set(
                    mapOf(
                        "userId" to uid,
                        "name" to name,
                        "type" to safeType,
                        "channel" to channel,
                        "active" to false,
                        "endpointUrl" to "",
                        "reading" to reading,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateIotNodeActive(nodeId: String, active: Boolean): Result<Unit> {
        var docPath = "users/unauthenticated/iot_nodes/$nodeId"
        return try {
            val uid = requireUserId()
            require(nodeId.isNotBlank()) { "Node ID cannot be blank" }
            val docRef = userDoc(uid).collection("iot_nodes").document(nodeId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateIotNodeEndpointAndReading(
        nodeId: String,
        endpointUrl: String? = null,
        reading: String? = null,
    ): Result<Unit> {
        var docPath = "users/unauthenticated/iot_nodes/$nodeId"
        return try {
            val uid = requireUserId()
            require(nodeId.isNotBlank()) { "Node ID cannot be blank" }
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (endpointUrl != null) updates["endpointUrl"] = endpointUrl.take(500)
            if (reading != null) updates["reading"] = reading.take(200)
            val docRef = userDoc(uid).collection("iot_nodes").document(nodeId)
            docPath = docRef.path
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addSchedule(
        label: String,
        hour: Int,
        minute: Int,
        repeatDaily: Boolean,
    ): Result<Unit> {
        var docPath = "users/unauthenticated/schedules"
        return try {
            val uid = requireUserId()
            val cleanLabel = label.trim().ifBlank { "Task Briefing Call" }.take(120)
            val cleanHour = hour.coerceIn(0, 23).toLong()
            val cleanMinute = minute.coerceIn(0, 59).toLong()
            val docRef = userDoc(uid).collection("schedules").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "label" to cleanLabel,
                    "hour" to cleanHour,
                    "minute" to cleanMinute,
                    "repeatDaily" to repeatDaily,
                    "enabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateScheduleEnabled(scheduleId: String, enabled: Boolean): Result<Unit> {
        var docPath = "users/unauthenticated/schedules/$scheduleId"
        return try {
            val uid = requireUserId()
            require(scheduleId.isNotBlank()) { "Schedule ID cannot be blank" }
            val docRef = userDoc(uid).collection("schedules").document(scheduleId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSchedule(scheduleId: String): Result<Unit> {
        var docPath = "users/unauthenticated/schedules/$scheduleId"
        return try {
            val uid = requireUserId()
            require(scheduleId.isNotBlank()) { "Schedule ID cannot be blank" }
            val docRef = userDoc(uid).collection("schedules").document(scheduleId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
