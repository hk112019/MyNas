package com.hang.mynas.feature.backup.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val MAX_LOGS = 200

/** 备份任务配置、同步签名与即时记录的本机持久化（JSON 文件，不依赖登录会话）。 */
class BackupStore(private val context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val root: File
        get() = File(appContext.filesDir, "backups").apply { mkdirs() }
    private val configFile: File
        get() = File(root, "tasks.json")
    private val logFile: File
        get() = File(root, "logs.json")
    private val lock = Any()

    private val _tasks = MutableStateFlow(readTasks())
    val tasks: StateFlow<List<BackupTaskConfig>> = _tasks.asStateFlow()
    private val _logs = MutableStateFlow(readLogs())
    /** 同步即时记录，最新在前。 */
    val logs: StateFlow<List<BackupRunLog>> = _logs.asStateFlow()

    private fun readLogs(): List<BackupRunLog> = synchronized(lock) {
        runCatching { json.decodeFromString<List<BackupRunLog>>(logFile.readText()) }
            .getOrDefault(emptyList())
    }

    private fun readTasks(): List<BackupTaskConfig> = synchronized(lock) {
        runCatching { json.decodeFromString<List<BackupTaskConfig>>(configFile.readText()) }
            .getOrDefault(emptyList())
    }

    private fun writeTasks(tasks: List<BackupTaskConfig>) {
        synchronized(lock) {
            runCatching { configFile.writeText(json.encodeToString(tasks)) }
        }
        _tasks.value = tasks
    }

    fun upsert(task: BackupTaskConfig) {
        val current = _tasks.value.toMutableList()
        val index = current.indexOfFirst { it.id == task.id }
        if (index >= 0) current[index] = task else current.add(task)
        writeTasks(current)
    }

    fun remove(taskId: String) {
        writeTasks(_tasks.value.filterNot { it.id == taskId })
        synchronized(lock) { runCatching { recordFile(taskId).delete() } }
        updateLogs(_logs.value.filterNot { it.taskId == taskId })
    }

    fun appendLog(log: BackupRunLog) {
        updateLogs((listOf(log) + _logs.value).take(MAX_LOGS))
    }

    fun clearLogs() = updateLogs(emptyList())

    private fun updateLogs(logs: List<BackupRunLog>) {
        synchronized(lock) { runCatching { logFile.writeText(json.encodeToString(logs)) } }
        _logs.value = logs
    }

    fun updateResult(taskId: String, result: String, syncedCount: Int, skippedCount: Int, atMillis: Long) {
        val current = _tasks.value
        val index = current.indexOfFirst { it.id == taskId }
        if (index < 0) return
        val updated = current.toMutableList()
        updated[index] = current[index].copy(
            lastRunMillis = atMillis,
            lastResult = result,
            lastSyncedCount = syncedCount,
            lastSkippedCount = skippedCount,
        )
        writeTasks(updated)
    }

    private fun recordFile(taskId: String): File = File(root, "sync_$taskId.json")

    fun readRecords(taskId: String): Map<String, BackupSyncRecord> = synchronized(lock) {
        val file = recordFile(taskId)
        if (!file.exists()) return@synchronized emptyMap()
        runCatching { json.decodeFromString<Map<String, BackupSyncRecord>>(file.readText()) }
            .getOrDefault(emptyMap())
    }

    fun writeRecords(taskId: String, records: Map<String, BackupSyncRecord>) {
        synchronized(lock) {
            runCatching { recordFile(taskId).writeText(json.encodeToString(records)) }
        }
    }
}
