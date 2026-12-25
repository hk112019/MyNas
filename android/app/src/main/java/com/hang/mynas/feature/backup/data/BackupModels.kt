package com.hang.mynas.feature.backup.data

import kotlinx.serialization.Serializable

/** 同步方向：单向上传（手机→NAS）、单向下载（NAS→手机）、双向同步（两端互相同步）。 */
enum class BackupDirection {
    UPLOAD_ONLY,
    DOWNLOAD_ONLY,
    BIDIRECTIONAL,
}

/** 本地来源：任意文件夹（SAF 目录树）或手机图片库。 */
enum class BackupSourceKind {
    FOLDER,
    DEVICE_IMAGES,
}

@Serializable
data class BackupTaskConfig(
    val id: String,
    val name: String,
    val profileId: String,
    val profileName: String,
    val sourceKind: BackupSourceKind = BackupSourceKind.FOLDER,
    /** SAF 目录树 Uri；使用 localPath 或图片库时为空。 */
    val localTreeUri: String = "",
    /** 手机文件系统绝对路径（如 /storage/emulated/0/Download），可直接选一级公共目录或相册目录。 */
    val localPath: String = "",
    /** NAS 上的目标共享文件夹绝对路径。 */
    val remoteFolder: String = "",
    val direction: BackupDirection = BackupDirection.UPLOAD_ONLY,
    val intervalMinutes: Int = 60,
    val wifiOnly: Boolean = true,
    /** 是否把「一端删除」传播到另一端；默认关闭，避免误删。 */
    val syncDeletions: Boolean = false,
    val enabled: Boolean = true,
    val lastRunMillis: Long = 0L,
    val lastResult: String = "",
    val lastSyncedCount: Int = 0,
    /** 上一轮因内容已存在而主动跳过的文件数。 */
    val lastSkippedCount: Int = 0,
)

/** 文件在某个端点的状态，用于判断新增/修改。 */
@Serializable
data class BackupFileState(val size: Long, val modifiedMillis: Long)

/** 上次成功同步后两端的签名，用于区分「哪一端发生了改动」。 */
@Serializable
data class BackupSyncRecord(
    val local: BackupFileState? = null,
    val remote: BackupFileState? = null,
)

enum class BackupOpKind { UPLOAD, DOWNLOAD, DELETE_LOCAL, DELETE_REMOTE }

data class BackupOperation(val relativePath: String, val kind: BackupOpKind)

/** 每次同步的即时记录，持久化后可在「同步记录」中查看。 */
@Serializable
data class BackupRunLog(
    val id: String,
    val taskId: String,
    val taskName: String,
    val atMillis: Long,
    val status: String,
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val deleted: Int = 0,
    /** 文件级明细，如「↑ IMG_001.jpg」，最多保留有限条。 */
    val details: List<String> = emptyList(),
)

enum class BackupRunStatus {
    SUCCESS,
    PARTIAL,
    SKIPPED_WIFI,
    NO_PERMISSION,
    NOT_CONNECTED,
    REMOTE_ERROR,
}

data class BackupRunResult(
    val taskId: String,
    val status: BackupRunStatus = BackupRunStatus.SUCCESS,
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val failed: Int = 0,
    /** 同步成功后各文件的两端签名。 */
    val records: Map<String, BackupSyncRecord> = emptyMap(),
    /** 内容校验判定为「已存在」而主动跳过的文件数。 */
    val skipped: Int = 0,
    /** 按同步记录传播删除的文件数。 */
    val deleted: Int = 0,
    /** 本次运行的文件级明细，用于即时记录。 */
    val details: List<String> = emptyList(),
)

private const val TIME_TOLERANCE_MS = 2_000L

internal fun sameFileState(a: BackupFileState?, b: BackupFileState?): Boolean =
    a != null && b != null && a.size == b.size &&
        kotlin.math.abs(a.modifiedMillis - b.modifiedMillis) <= TIME_TOLERANCE_MS

/**
 * 规划一次同步需要执行的操作。纯函数，便于单元测试三种方向。
 *
 * 缓存记录的是「上一轮同步完成后」两端的签名，因此可以区分本地改动、远端改动与双方同时改动，
 * 避免 DSM 上传时间与手机文件时间不一致导致每轮重复传输。删除不传播，防止误删另一端数据。
 *
 * 若两端内容指纹（大小 + 头部内容）一致，说明文件已经备份过，无论时间、缓存或安装状态如何，
 * 都主动跳过，不产生任何传输操作。
 */
fun planBackupOperations(
    direction: BackupDirection,
    local: Map<String, BackupFileState>,
    remote: Map<String, BackupFileState>,
    cache: Map<String, BackupSyncRecord>,
    localFingerprints: Map<String, String> = emptyMap(),
    remoteFingerprints: Map<String, String> = emptyMap(),
    /** 删除传播已接管的文件：不再按「一端缺失」补传，避免与删除操作互相打架。 */
    suppressedKeys: Set<String> = emptySet(),
): List<BackupOperation> = buildList {
    (local.keys + remote.keys).sorted().forEach { key ->
        if (key in suppressedKeys) return@forEach
        val l = local[key]
        val r = remote[key]
        val localFingerprint = localFingerprints[key]
        // 内容校验优先级最高
        if (l != null && r != null && !localFingerprint.isNullOrBlank() &&
            localFingerprint == remoteFingerprints[key]
        ) {
            return@forEach
        }
        val record = cache[key]
        val cachedLocal = record?.local
        val cachedRemote = record?.remote
        val localChanged = l != null && !sameFileState(cachedLocal, l)
        val remoteChanged = r != null && !sameFileState(cachedRemote, r)

        when (direction) {
            BackupDirection.UPLOAD_ONLY -> {
                if (l == null) return@forEach
                if (r == null || (localChanged && (!remoteChanged || l.modifiedMillis >= r.modifiedMillis))) {
                    add(BackupOperation(key, BackupOpKind.UPLOAD))
                }
            }
            BackupDirection.DOWNLOAD_ONLY -> {
                if (r == null) return@forEach
                if (l == null || (remoteChanged && (!localChanged || r.modifiedMillis >= l.modifiedMillis))) {
                    add(BackupOperation(key, BackupOpKind.DOWNLOAD))
                }
            }
            BackupDirection.BIDIRECTIONAL -> {
                when {
                    l == null -> add(BackupOperation(key, BackupOpKind.DOWNLOAD))
                    r == null -> add(BackupOperation(key, BackupOpKind.UPLOAD))
                    localChanged && !remoteChanged -> add(BackupOperation(key, BackupOpKind.UPLOAD))
                    !localChanged && remoteChanged -> add(BackupOperation(key, BackupOpKind.DOWNLOAD))
                    localChanged && remoteChanged -> add(
                        BackupOperation(key, if (l.modifiedMillis >= r.modifiedMillis) BackupOpKind.UPLOAD else BackupOpKind.DOWNLOAD),
                    )
                    !sameFileState(l, r) -> add(
                        BackupOperation(key, if (l.modifiedMillis >= r.modifiedMillis) BackupOpKind.UPLOAD else BackupOpKind.DOWNLOAD),
                    )
                }
            }
        }
    }
}

/**
 * 可选删除传播：只处理「上次同步成功后两端都存在」的文件，避免把从未同步过的文件当成删除。
 * 单向时只有来源端的删除会传播；双向时两端删除都会传播，形成真正的镜像同步。
 */
fun planDeletionOperations(
    direction: BackupDirection,
    local: Map<String, BackupFileState>,
    remote: Map<String, BackupFileState>,
    cache: Map<String, BackupSyncRecord>,
    syncDeletions: Boolean,
): List<BackupOperation> {
    if (!syncDeletions) return emptyList()
    val localIsSource = direction != BackupDirection.DOWNLOAD_ONLY
    val remoteIsSource = direction != BackupDirection.UPLOAD_ONLY
    return buildList {
        cache.keys.sorted().forEach { key ->
            val record = cache[key] ?: return@forEach
            if (record.local == null || record.remote == null) return@forEach
            when {
                local[key] == null && remote[key] != null && localIsSource ->
                    add(BackupOperation(key, BackupOpKind.DELETE_REMOTE))
                remote[key] == null && local[key] != null && remoteIsSource ->
                    add(BackupOperation(key, BackupOpKind.DELETE_LOCAL))
            }
        }
    }
}
