package com.hang.mynas.feature.backup.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.hang.mynas.R
import com.hang.mynas.core.model.MutationResult
import com.hang.mynas.core.notifications.AppNotificationCenter
import com.hang.mynas.core.session.SessionManager
import com.hang.mynas.feature.files.data.FileStationRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val MAX_OPERATIONS_PER_RUN = 200
private const val MAX_REMOTE_DEPTH = 2
private const val PAGE_LIMIT = 500
/** 每轮最多抽检多少个「索引缺失但两端同名同大小」的远端文件，避免后台任务请求过多。 */
private const val MAX_FINGERPRINT_CHECKS_PER_RUN = 40
private const val INDEX_MAX_BYTES = 4L * 1024L * 1024L
/** 单条即时记录最多保存的文件级明细条数。 */
private const val MAX_LOG_DETAILS = 30

private fun indexName(taskId: String): String = ".mynas-backup-$taskId.json"

/** 自动备份执行引擎：列举两端文件、规划差异、调用 FileStation 上传/下载并保存同步签名。 */
class BackupSyncEngine(
    private val context: Context,
    private val store: BackupStore,
    private val sessionManagerProvider: () -> SessionManager = { SessionManager(context.applicationContext) },
) {
    private val appContext = context.applicationContext
    private val indexJson = Json { ignoreUnknownKeys = true }

    suspend fun sync(task: BackupTaskConfig): BackupRunResult = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        if (task.wifiOnly && !isOnWifi()) {
            return@withContext finish(task, BackupRunResult(task.id, BackupRunStatus.SKIPPED_WIFI), startedAt)
        }
        if (task.sourceKind == BackupSourceKind.DEVICE_IMAGES &&
            task.localPath.isBlank() && !hasImagePermission()
        ) {
            return@withContext finish(task, BackupRunResult(task.id, BackupRunStatus.NO_PERMISSION), startedAt)
        }
        if (task.localPath.isNotBlank() && !hasAllFilesAccess()) {
            return@withContext finish(task, BackupRunResult(task.id, BackupRunStatus.NO_PERMISSION), startedAt)
        }
        val hasLocalSource = task.localPath.isNotBlank() ||
            (task.sourceKind == BackupSourceKind.FOLDER && task.localTreeUri.isNotBlank()) ||
            (task.sourceKind == BackupSourceKind.DEVICE_IMAGES && task.localPath.isBlank())
        if (task.remoteFolder.isBlank() || !hasLocalSource) {
            return@withContext finish(task, BackupRunResult(task.id, BackupRunStatus.REMOTE_ERROR), startedAt)
        }

        val manager = sessionManagerProvider()
        val profile = manager.state.value.profiles.firstOrNull { it.id == task.profileId }
        val workspace = profile?.let { runCatching { manager.ensureProfileConnectedInBackground(it) }.getOrNull() }
            ?: return@withContext finish(task, BackupRunResult(task.id, BackupRunStatus.NOT_CONNECTED), startedAt)
        val repo = FileStationRepository(workspace)

        val remote = mutableMapOf<String, BackupFileState>()
        runCatching { collectRemote(repo, task.remoteFolder.trimEnd('/'), "", 0, remote) }
            .onFailure {
                return@withContext finish(task, BackupRunResult(task.id, BackupRunStatus.REMOTE_ERROR), startedAt)
            }
        val localEntries = readLocal(task)
        val local = localEntries.associate { it.relativePath to it.state }
        // 只认内容的指纹：修改时间变化、复制照片、重装应用都不会导致重复备份。
        val localFingerprints = localEntries.associate { entry ->
            entry.relativePath to fingerprintOf(entry.open(), entry.state.size)
        }.filterValues { it.isNotBlank() }
        val cache = store.readRecords(task.id)
        val rootFolder = task.remoteFolder.trimEnd('/')

        // 指纹索引存在 NAS 目标目录（隐藏文件），换手机或清数据后依然能识别已备份内容。
        val index = readIndex(repo, rootFolder, task.id).toMutableMap()
        var indexDirty = false
        val remoteFingerprints = index.toMutableMap()
        // 旧任务首次写索引时，对两端同名同大小的文件做一次远端头部抽检，避免整库重传。
        val checkCandidates = local.keys.filter { key ->
            key in remote && key !in index && localFingerprints[key] != null &&
                local[key]?.size == remote[key]?.size
        }.sorted().take(MAX_FINGERPRINT_CHECKS_PER_RUN)
        checkCandidates.forEach { key ->
            val fp = remoteFingerprint(repo, "$rootFolder/${key.trimStart('/')}", remote.getValue(key).size)
            if (fp.isNotBlank()) {
                remoteFingerprints[key] = fp
                index[key] = fp
                indexDirty = true
            }
        }

        val deletions = planDeletionOperations(task.direction, local, remote, cache, task.syncDeletions)
        val deletionKeys = deletions.map { it.relativePath }.toSet()
        // 删除优先执行，且被删除接管的文件不再参与补传规划。
        val operations = (
            deletions + planBackupOperations(
                task.direction, local, remote, cache, localFingerprints, remoteFingerprints, deletionKeys,
            )
            ).take(MAX_OPERATIONS_PER_RUN)
        val skipped = local.keys.count { key ->
            key in remote && localFingerprints[key] != null &&
                localFingerprints[key] == remoteFingerprints[key]
        }
        val details = mutableListOf<String>()
        fun note(text: String) {
            if (details.size < MAX_LOG_DETAILS) details.add(text)
        }

        val records = cache.toMutableMap()
        // 主动跳过的文件补建签名基线，下一轮的「哪一端改动」判断同样稳定。
        local.keys.forEach { key ->
            if (key in remote && localFingerprints[key] != null &&
                localFingerprints[key] == remoteFingerprints[key] && !records.containsKey(key)
            ) {
                records[key] = BackupSyncRecord(local = local[key], remote = remote[key])
            }
        }
        var uploaded = 0
        var downloaded = 0
        var failed = 0
        var deleted = 0
        val uploadedPaths = mutableListOf<Pair<String, String>>()
        val downloadedKeys = mutableListOf<String>()
        val deletedKeys = mutableListOf<String>()

        // 只索引本轮待上传项，重复路径沿用原先首次匹配的语义。
        val uploadKeys = operations.filter { it.kind == BackupOpKind.UPLOAD }
            .mapTo(mutableSetOf()) { it.relativePath }
        val uploads = localEntries.indexRequested(uploadKeys)
        operations.forEach { op ->
            when (op.kind) {
                BackupOpKind.UPLOAD -> {
                    val entry = uploads[op.relativePath]
                    val staged = entry?.let { stage(it) }
                    if (entry == null || staged == null) {
                        failed++
                        note("! ↑ ${op.relativePath}")
                    } else {
                        val parent = remoteFolderFor(task.remoteFolder, op.relativePath)
                        ensureRemoteSubfolders(repo, task.remoteFolder, op.relativePath)
                        val result = runCatching {
                            repo.uploadFile(
                                destinationFolder = parent,
                                filename = op.relativePath.substringAfterLast('/'),
                                contentType = mimeTypeFor(op.relativePath),
                                contentLength = staged.length(),
                                overwrite = true,
                                openInputStream = { FileInputStream(staged) },
                            )
                        }.getOrNull()
                        if (result is MutationResult.ConfirmedSuccess) {
                            uploaded++
                            uploadedPaths += op.relativePath to "${parent.trimEnd('/')}/${op.relativePath.substringAfterLast('/')}"
                            localFingerprints[op.relativePath]?.let { fp ->
                                index[op.relativePath] = fp
                                indexDirty = true
                            }
                            note("↑ ${op.relativePath}")
                        } else {
                            failed++
                            note("! ↑ ${op.relativePath}")
                        }
                        staged.delete()
                    }
                }
                BackupOpKind.DOWNLOAD -> {
                    val remoteState = remote[op.relativePath]
                    val parent = remoteFolderFor(task.remoteFolder, op.relativePath)
                    val remotePath = "${parent.trimEnd('/')}/${op.relativePath.substringAfterLast('/')}"
                    val output = when {
                        task.localPath.isNotBlank() -> BackupLocalSources.writeToPath(
                            task.localPath, op.relativePath,
                        )
                        task.sourceKind == BackupSourceKind.FOLDER -> BackupLocalSources.writeToFolder(
                            appContext, task.localTreeUri, op.relativePath, mimeTypeFor(op.relativePath),
                        )
                        else -> BackupLocalSources.createDeviceImage(
                            appContext, op.relativePath, mimeTypeFor(op.relativePath),
                        )
                    }
                    if (output == null || remoteState == null) {
                        runCatching { output?.close() }
                        failed++
                        note("! ↓ ${op.relativePath}")
                    } else {
                        val ok = runCatching {
                            output.use { stream ->
                                repo.downloadToOutput(
                                    paths = listOf(remotePath),
                                    output = stream,
                                    expectedBytes = remoteState.size,
                                )
                            }
                        }.isSuccess
                        if (ok) {
                            downloaded++
                            downloadedKeys += op.relativePath
                            note("↓ ${op.relativePath}")
                        } else {
                            failed++
                            note("! ↓ ${op.relativePath}")
                        }
                    }
                }
                BackupOpKind.DELETE_REMOTE -> {
                    val path = "$rootFolder/${op.relativePath.trimStart('/')}"
                    val result = runCatching { repo.delete(listOf(path)) }.getOrNull()
                    if (result is MutationResult.ConfirmedSuccess) {
                        deleted++
                        deletedKeys += op.relativePath
                        note("✕ NAS ${op.relativePath}")
                    } else {
                        failed++
                        note("! ✕ NAS ${op.relativePath}")
                    }
                }
                BackupOpKind.DELETE_LOCAL -> {
                    if (BackupLocalSources.deleteLocal(appContext, task, op.relativePath)) {
                        deleted++
                        deletedKeys += op.relativePath
                        note("✕ 本机 ${op.relativePath}")
                    } else {
                        failed++
                        note("! ✕ 本机 ${op.relativePath}")
                    }
                }
            }
        }

        // 批量回读上传后的远端签名，避免服务器时间与本地时间差造成下一轮重复传输。
        if (uploadedPaths.isNotEmpty()) {
            val info = uploadedPaths.map { it.second }
                .chunked(100)
                .flatMap { chunk -> runCatching { repo.getInfo(chunk) }.getOrDefault(emptyList()) }
            val byPath = info.associateBy { it.path }
            uploadedPaths.forEach { (key, path) ->
                val item = byPath[path]
                records[key] = BackupSyncRecord(
                    local = local[key],
                    remote = item?.let {
                        BackupFileState(it.size, (it.modifiedEpochSeconds ?: 0L) * 1_000L)
                    } ?: BackupFileState(local[key]?.size ?: 0L, System.currentTimeMillis()),
                )
            }
        }
        if (downloadedKeys.isNotEmpty()) {
            val refreshedEntries = readLocal(task)
            val downloads = refreshedEntries.indexRequested(downloadedKeys.toSet())
            val refreshed = refreshedEntries.associate { it.relativePath to it.state }
            downloadedKeys.forEach { key ->
                records[key] = BackupSyncRecord(local = refreshed[key], remote = remote[key])
                // 下载完成后两端内容一致，把该指纹登记进索引，下一轮即可直接跳过。
                val fp = remoteFingerprints[key]
                    ?: downloads[key]
                        ?.let { fingerprintOf(it.open(), it.state.size) }
                        ?.takeIf { it.isNotBlank() }
                if (fp != null) index[key] = fp else index.remove(key)
                indexDirty = true
            }
        }
        // 删除传播成功后两端都不再持有该文件，清掉签名与索引，避免下一轮重复删除。
        deletedKeys.forEach { key ->
            records.remove(key)
            if (index.remove(key) != null) indexDirty = true
        }
        // 两端都已不存在的文件清理缓存记录与索引条目，避免无限增长。
        val presentKeys = (local.keys + remote.keys).toSet()
        records.keys.retainAll(presentKeys)
        if (index.keys.retainAll(presentKeys)) indexDirty = true
        if (indexDirty) writeIndex(repo, rootFolder, task.id, index)

        val status = when {
            failed > 0 -> BackupRunStatus.PARTIAL
            else -> BackupRunStatus.SUCCESS
        }
        finish(
            task,
            BackupRunResult(
                taskId = task.id,
                status = status,
                uploaded = uploaded,
                downloaded = downloaded,
                failed = failed,
                records = records.toMap(),
                skipped = skipped,
                deleted = deleted,
                details = details.toList(),
            ),
            startedAt,
        )
    }

    private fun finish(task: BackupTaskConfig, result: BackupRunResult, startedAt: Long): BackupRunResult {
        if (result.records.isNotEmpty()) store.writeRecords(task.id, result.records)
        val synced = result.uploaded + result.downloaded
        store.updateResult(task.id, result.status.name, synced, result.skipped, startedAt)
        // 即时记录：后台定时同步也会留下可查的运行明细。
        store.appendLog(
            BackupRunLog(
                id = UUID.randomUUID().toString(),
                taskId = task.id,
                taskName = task.name,
                atMillis = startedAt,
                status = result.status.name,
                uploaded = result.uploaded,
                downloaded = result.downloaded,
                skipped = result.skipped,
                failed = result.failed,
                deleted = result.deleted,
                details = result.details,
            ),
        )
        if (synced > 0 || result.deleted > 0) {
            notifyResult(task.name, synced, result.deleted, result.failed, result.skipped)
        }
        return result
    }

    /** 读取 NAS 上的内容指纹索引；文件不存在或格式异常时按空索引处理，不影响同步。 */
    private suspend fun readIndex(
        repo: FileStationRepository,
        rootFolder: String,
        taskId: String,
    ): Map<String, String> {
        val path = "$rootFolder/${indexName(taskId)}"
        val bytes = runCatching { repo.readPreviewBytes(path, maxBytes = INDEX_MAX_BYTES) }.getOrNull()
            ?: return emptyMap()
        return runCatching { indexJson.decodeFromString<Map<String, String>>(bytes.toString(Charsets.UTF_8)) }
            .getOrDefault(emptyMap())
    }

    /** 只读取远端文件头部计算指纹，用于对「索引缺失但疑似已备份」的文件做一次性校验。 */
    private suspend fun remoteFingerprint(
        repo: FileStationRepository,
        path: String,
        size: Long,
    ): String {
        val output = ByteArrayOutputStream()
        val ok = runCatching {
            if (size <= FINGERPRINT_SAMPLE_BYTES) {
                repo.downloadToOutput(listOf(path), output, expectedBytes = size)
            } else {
                repo.downloadToOutput(
                    paths = listOf(path),
                    output = output,
                    expectedBytes = null,
                    range = 0L until FINGERPRINT_SAMPLE_BYTES.toLong(),
                )
            }
        }.isSuccess
        return if (ok) fingerprintOf(output.toByteArray(), size) else ""
    }

    /** 索引写回失败不影响本轮已完成的传输，只会导致下一轮重新抽检。 */
    private suspend fun writeIndex(
        repo: FileStationRepository,
        rootFolder: String,
        taskId: String,
        index: Map<String, String>,
    ): Boolean {
        val name = indexName(taskId)
        val file = File(File(appContext.cacheDir, "backup_stage").apply { mkdirs() }, name)
        return try {
            file.writeText(indexJson.encodeToString(index))
            val result = repo.uploadFile(
                destinationFolder = rootFolder,
                filename = name,
                contentType = "application/json",
                contentLength = file.length(),
                overwrite = true,
                openInputStream = { FileInputStream(file) },
            )
            result is MutationResult.ConfirmedSuccess
        } catch (_: Throwable) {
            false
        } finally {
            file.delete()
        }
    }

    private fun List<LocalFileEntry>.indexRequested(keys: Set<String>): Map<String, LocalFileEntry> {
        if (keys.isEmpty()) return emptyMap()
        val result = HashMap<String, LocalFileEntry>()
        for (entry in this) {
            if (entry.relativePath in keys) result.putIfAbsent(entry.relativePath, entry)
            if (result.size == keys.size) break
        }
        return result
    }

    /** 本地来源优先级：直接路径 > SAF 目录树 > 手机图片库。 */
    private fun readLocal(task: BackupTaskConfig): List<LocalFileEntry> = when {
        task.localPath.isNotBlank() -> BackupLocalSources.listPath(
            task.localPath,
            imagesOnly = task.sourceKind == BackupSourceKind.DEVICE_IMAGES,
        )
        task.sourceKind == BackupSourceKind.FOLDER ->
            BackupLocalSources.listFolder(appContext, task.localTreeUri)
        else -> BackupLocalSources.listDeviceImages(appContext)
    }

    private suspend fun collectRemote(
        repo: FileStationRepository,
        folderPath: String,
        prefix: String,
        depth: Int,
        out: MutableMap<String, BackupFileState>,
    ) {
        var offset = 0
        while (offset < 5_000) {
            val page = repo.listFolder(folderPath, offset = offset, limit = PAGE_LIMIT)
            page.items.filter { !it.name.startsWith(".") }.forEach { item ->
                val key = if (prefix.isEmpty()) item.name else "$prefix/${item.name}"
                if (item.isDir) {
                    if (depth < MAX_REMOTE_DEPTH) collectRemote(repo, item.path, key, depth + 1, out)
                } else {
                    out[key] = BackupFileState(item.size, (item.modifiedEpochSeconds ?: 0L) * 1_000L)
                }
            }
            offset += page.items.size
            if (page.items.isEmpty() || !page.hasMore) break
        }
    }

    private suspend fun ensureRemoteSubfolders(
        repo: FileStationRepository,
        root: String,
        relativePath: String,
    ) {
        val subDirs = relativePath.split('/').dropLast(1).filter { it.isNotBlank() }
        if (subDirs.isEmpty()) return
        var parent = root.trimEnd('/')
        subDirs.forEach { name ->
            runCatching { repo.createFolder(parent, name) }
            parent = "$parent/$name"
        }
    }

    private fun remoteFolderFor(root: String, relativePath: String): String {
        val sub = relativePath.substringBeforeLast('/', "")
        return if (sub.isBlank()) root.trimEnd('/') else "${root.trimEnd('/')}/$sub"
    }

    private fun stage(entry: LocalFileEntry): File? {
        val dir = File(appContext.cacheDir, "backup_stage").apply { mkdirs() }
        val target = File(dir, UUID.randomUUID().toString())
        return try {
            val input = entry.open() ?: return null
            input.use { source -> target.outputStream().use { sink -> source.copyTo(sink) } }
            target
        } catch (_: Throwable) {
            target.delete()
            null
        }
    }

    private fun hasImagePermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED
    }

    /** Android 11+ 直接访问公共目录需要「所有文件访问权限」。 */
    private fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    private fun isOnWifi(): Boolean {
        val manager = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) } ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun notifyResult(name: String, synced: Int, deleted: Int, failed: Int, skipped: Int) {
        if (!AppNotificationCenter.areNotificationsPermitted(appContext)) return
        AppNotificationCenter.ensureChannels(appContext)
        val notification = NotificationCompat.Builder(appContext, AppNotificationCenter.CHANNEL_TRANSFER_RESULT)
            .setSmallIcon(R.drawable.ic_stat_lanstash)
            .setContentTitle(appContext.getString(R.string.backup_notify_title, name))
            .setContentText(appContext.getString(R.string.backup_notify_body, synced, deleted, skipped, failed))
            .setAutoCancel(true)
            .build()
        runCatching {
            appContext.getSystemService(android.app.NotificationManager::class.java)
                ?.notify(4300 + name.hashCode().and(0xfff), notification)
        }
    }
}
