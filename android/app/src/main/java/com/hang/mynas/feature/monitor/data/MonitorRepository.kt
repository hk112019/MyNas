package com.hang.mynas.feature.monitor.data

import com.hang.mynas.core.session.ConnectedWorkspace
import com.hang.mynas.feature.downloads.data.DownloadStationRepository
import com.hang.mynas.feature.nas.data.NasAdminRepository
import com.hang.mynas.network.arrayValue
import com.hang.mynas.network.int
import com.hang.mynas.network.long
import com.hang.mynas.network.objectValue
import com.hang.mynas.network.string
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** 首页小组件与监控页共用的 NAS 状态快照（不含证书有效期检测）。 */
data class MonitorSnapshot(
    val online: Boolean = false,
    val hasData: Boolean = false,
    val model: String = "",
    val firmwareVersion: String = "",
    val cpuPercent: Int? = null,
    val memoryPercent: Int? = null,
    val swapPercent: Int? = null,
    val temperatureCelsius: Int? = null,
    val uptimeText: String = "",
    val networkRxBytesPerSec: Long = 0L,
    val networkTxBytesPerSec: Long = 0L,
    val diskReadBytesPerSec: Long = 0L,
    val diskWriteBytesPerSec: Long = 0L,
    val diskUtilizationPercent: Int? = null,
    val totalStorageBytes: Long = 0L,
    val usedStorageBytes: Long = 0L,
    val downloadSpeedBytes: Long = 0L,
    val uploadSpeedBytes: Long = 0L,
    val activeTasks: Int = 0,
    val capturedAtMillis: Long = 0L,
)

/** 趋势图的单次采样点。 */
data class MonitorSample(
    val cpuPercent: Float,
    val memoryPercent: Float,
    val rxBytesPerSec: Long,
    val txBytesPerSec: Long,
)

fun MonitorSnapshot.toSample(): MonitorSample = MonitorSample(
    cpuPercent = (cpuPercent ?: 0).toFloat(),
    memoryPercent = (memoryPercent ?: 0).toFloat(),
    rxBytesPerSec = networkRxBytesPerSec,
    txBytesPerSec = networkTxBytesPerSec,
)

private data class UtilizationReading(
    val cpuPercent: Int?,
    val memoryPercent: Int?,
    val rxBytesPerSec: Long,
    val txBytesPerSec: Long,
)

/** 状态监控数据采集：复用 NAS 管理与 Download Station 仓储，复用 DSM 登录会话。 */
class MonitorRepository(private val workspace: ConnectedWorkspace) {
    private val admin = NasAdminRepository(workspace)
    private val downloads = DownloadStationRepository(workspace)

    /** 保留原有概览和非管理员回退逻辑，首页无需下载站数据。 */
    suspend fun loadWidget(): MonitorSnapshot = loadOverview(includeDownloads = false)

    suspend fun load(): MonitorSnapshot = loadOverview(includeDownloads = true)

    private suspend fun loadOverview(includeDownloads: Boolean): MonitorSnapshot = withContext(Dispatchers.IO) {
        val overview = requestOrNull { admin.getOverview() }
        val utilization = if (overview == null) readUtilization() else null
        val stats = if (includeDownloads) requestOrNull { downloads.getStats() } else null
        val tasks = if (includeDownloads) {
            requestOrNull { downloads.listTasks(limit = 100) } ?: emptyList()
        } else emptyList()
        val activeTasks = tasks.count { task ->
            task.status.equals("downloading", ignoreCase = true) ||
                task.status.equals("uploading", ignoreCase = true) ||
                task.status.equals("waiting", ignoreCase = true) ||
                task.status.equals("paused", ignoreCase = true)
        }
        val cpu = overview?.cpuUsagePercent ?: utilization?.cpuPercent
        val memory = overview?.memoryUsagePercent ?: utilization?.memoryPercent
        val rx = overview?.networkRxBytesPerSec ?: utilization?.rxBytesPerSec ?: 0L
        val tx = overview?.networkTxBytesPerSec ?: utilization?.txBytesPerSec ?: 0L
        MonitorSnapshot(
            online = overview != null || utilization != null,
            hasData = overview != null || utilization != null || stats != null,
            model = overview?.model.orEmpty(),
            firmwareVersion = overview?.firmwareVersion.orEmpty(),
            cpuPercent = cpu,
            memoryPercent = memory,
            swapPercent = overview?.swapUsagePercent,
            temperatureCelsius = overview?.temperatureCelsius,
            uptimeText = overview?.uptimeText.orEmpty(),
            networkRxBytesPerSec = rx,
            networkTxBytesPerSec = tx,
            diskReadBytesPerSec = overview?.diskReadBytesPerSec ?: 0L,
            diskWriteBytesPerSec = overview?.diskWriteBytesPerSec ?: 0L,
            diskUtilizationPercent = overview?.diskUtilizationPercent,
            totalStorageBytes = overview?.totalStorageBytes ?: 0L,
            usedStorageBytes = overview?.usedStorageBytes ?: 0L,
            downloadSpeedBytes = stats?.downloadSpeed ?: 0L,
            uploadSpeedBytes = stats?.uploadSpeed ?: 0L,
            activeTasks = activeTasks,
            capturedAtMillis = System.currentTimeMillis(),
        )
    }

    private suspend fun <T> requestOrNull(request: suspend () -> T): T? = try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /** 无管理员权限时，仅靠 SYNO.Core.System.Utilization 也能拿到 CPU / 内存 / 网络。 */
    private suspend fun readUtilization(): UtilizationReading? {
        val cap = workspace.capability("SYNO.Core.System.Utilization") ?: return null
        val data = requestOrNull {
            workspace.api.call(
                workspace.resolvedProfile,
                workspace.session,
                cap,
                "get",
                preferredVersion = 1,
                parameters = mapOf("type" to "current", "resource" to "all"),
            )
        } ?: return null
        val cpu = data.objectValue("cpu")?.let {
            ((it.int("user_load") ?: 0) + (it.int("system_load") ?: 0) + (it.int("other_load") ?: 0))
                .coerceIn(0, 100)
        }
        val memory = data.objectValue("memory")?.int("real_usage")
        val network = data.arrayValue("network").mapNotNull { it as? JsonObject }
        val total = network.firstOrNull { it.string("device")?.equals("total", ignoreCase = true) == true }
            ?: network.firstOrNull()
        return UtilizationReading(
            cpuPercent = cpu,
            memoryPercent = memory,
            rxBytesPerSec = total?.long("rx") ?: 0L,
            txBytesPerSec = total?.long("tx") ?: 0L,
        )
    }
}
