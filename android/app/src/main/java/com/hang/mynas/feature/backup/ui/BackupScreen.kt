package com.hang.mynas.feature.backup.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.hang.mynas.R
import com.hang.mynas.core.designsystem.LanStashCard
import com.hang.mynas.core.designsystem.LanStashDialogTextField
import com.hang.mynas.core.designsystem.LanStashModalDialog
import com.hang.mynas.core.designsystem.LocalToastController
import com.hang.mynas.core.session.ConnectedWorkspace
import com.hang.mynas.core.session.SessionManager
import com.hang.mynas.core.ui.NasFolderPickerDialog
import com.hang.mynas.feature.backup.data.BackupDirection
import com.hang.mynas.feature.backup.data.BackupRunLog
import com.hang.mynas.feature.backup.data.BackupRunStatus
import com.hang.mynas.feature.backup.data.BackupSourceKind
import com.hang.mynas.feature.backup.data.BackupStore
import com.hang.mynas.feature.backup.data.BackupSyncEngine
import com.hang.mynas.feature.backup.data.BackupTaskConfig
import com.hang.mynas.feature.backup.data.BackupWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

private data class BackupEditor(
    val id: String? = null,
    val name: String = "",
    val sourceKind: BackupSourceKind = BackupSourceKind.FOLDER,
    val localTreeUri: String = "",
    val localPath: String = "",
    val remoteFolder: String = "",
    val direction: BackupDirection = BackupDirection.UPLOAD_ONLY,
    val intervalMinutes: Int = 60,
    val wifiOnly: Boolean = true,
    val syncDeletions: Boolean = false,
)

private val INTERVALS = listOf(15, 30, 60, 180, 360, 1_440)

/** 一级公共目录快捷入口：系统目录选择器禁止直接选择这些根目录，改用文件系统路径访问。 */
private data class CommonDir(val labelRes: Int, val relative: String)

private val COMMON_DIRS = listOf(
    CommonDir(R.string.backup_dir_download, "Download"),
    CommonDir(R.string.backup_dir_dcim, "DCIM"),
    CommonDir(R.string.backup_dir_camera, "DCIM/Camera"),
    CommonDir(R.string.backup_dir_pictures, "Pictures"),
    CommonDir(R.string.backup_dir_screenshots, "Pictures/Screenshots"),
    CommonDir(R.string.backup_dir_movies, "Movies"),
    CommonDir(R.string.backup_dir_music, "Music"),
    CommonDir(R.string.backup_dir_documents, "Documents"),
    CommonDir(R.string.backup_dir_storage, ""),
)

private fun phonePath(relative: String): String {
    val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
    return if (relative.isEmpty()) root else "$root/$relative"
}

/** 自动备份：文件与手机图片均可配置单向备份或双向同步。 */
@Composable
fun BackupScreen(
    workspace: ConnectedWorkspace,
    sessionManager: SessionManager,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val toast = LocalToastController.current
    val store = remember(appContext) { BackupStore(appContext) }
    val engine = remember(appContext) { BackupSyncEngine(appContext, store) { sessionManager } }
    val tasks by store.tasks.collectAsState()
    val logs by store.logs.collectAsState()
    var editor by remember { mutableStateOf<BackupEditor?>(null) }
    var showLogs by remember { mutableStateOf(false) }
    var folderPickerFor by remember { mutableStateOf<BackupEditor?>(null) }
    var syncingId by remember { mutableStateOf<String?>(null) }
    var permissionVersion by remember { mutableStateOf(0) }
    val imagePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val hasImagePermission = remember(permissionVersion) {
        ContextCompat.checkSelfPermission(appContext, imagePermission) == PackageManager.PERMISSION_GRANTED
    }
    val hasAllFilesAccess = remember(permissionVersion) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { permissionVersion++ }
    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { permissionVersion++ }
    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        appContext.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        editor = editor?.copy(localTreeUri = uri.toString(), localPath = "")
    }
    val errorLabel = stringResource(R.string.backup_save_incomplete)
    val syncFailedLabel = stringResource(R.string.backup_sync_failed)
    val permissionNeededLabel = stringResource(R.string.backup_permission_needed)
    val allFilesNeededLabel = stringResource(R.string.backup_all_files_needed)
    fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            allFilesLauncher.launch(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${appContext.packageName}"),
                ),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    text = stringResource(R.string.backup_subtitle, workspace.profile.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { showLogs = true }) {
                Icon(
                    Icons.Outlined.History,
                    contentDescription = stringResource(R.string.backup_logs_title),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Button(onClick = {
                editor = BackupEditor(remoteFolder = "/")
                BackupWorker.ensureScheduled(appContext)
            }) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.backup_add))
            }
        }

        LanStashCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Backup,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.backup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (tasks.isEmpty()) {
            LanStashCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Text(
                    stringResource(R.string.backup_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        tasks.forEach { task ->
            BackupTaskCard(
                task = task,
                syncing = syncingId == task.id,
                onToggle = { enabled -> store.upsert(task.copy(enabled = enabled)) },
                onEdit = { editor = task.toEditor() },
                onDelete = { store.remove(task.id) },
                onSyncNow = {
                    syncingId = task.id
                    scope.launch {
                        val result = runCatching { engine.sync(task) }.getOrNull()
                        syncingId = null
                        if (result == null) {
                            toast.showError(syncFailedLabel)
                        } else {
                            toast.showSuccess(
                                appContext.getString(
                                    R.string.backup_sync_finished_detail,
                                    result.uploaded,
                                    result.downloaded,
                                    result.deleted,
                                    result.skipped,
                                    result.failed,
                                ),
                            )
                        }
                    }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    folderPickerFor?.let { current ->
        NasFolderPickerDialog(
            workspace = workspace,
            title = stringResource(R.string.backup_pick_remote),
            initialPath = current.remoteFolder,
            onSelect = { path ->
                editor = editor?.copy(remoteFolder = path)
                folderPickerFor = null
            },
            onDismiss = { folderPickerFor = null },
        )
    }

    editor?.let { current ->
        BackupEditorDialog(
            editor = current,
            onChange = { editor = it },
            hasImagePermission = hasImagePermission,
            hasAllFilesAccess = hasAllFilesAccess,
            onDismiss = { editor = null },
            onPickFolder = { treeLauncher.launch(null) },
            onPickRemote = { folderPickerFor = current },
            onRequestImagePermission = { permissionLauncher.launch(imagePermission) },
            onRequestAllFilesAccess = { requestAllFilesAccess() },
            onSave = { result ->
                val hasLocalSource = result.localPath.isNotBlank() ||
                    (result.sourceKind == BackupSourceKind.FOLDER && result.localTreeUri.isNotBlank()) ||
                    result.sourceKind == BackupSourceKind.DEVICE_IMAGES
                if (result.name.isBlank() || result.remoteFolder.isBlank() || !hasLocalSource) {
                    toast.showError(errorLabel)
                    return@BackupEditorDialog
                }
                if (result.localPath.isNotBlank() && !hasAllFilesAccess) {
                    toast.showError(allFilesNeededLabel)
                    return@BackupEditorDialog
                }
                if (result.sourceKind == BackupSourceKind.DEVICE_IMAGES &&
                    result.localPath.isBlank() && !hasImagePermission
                ) {
                    toast.showError(permissionNeededLabel)
                    return@BackupEditorDialog
                }
                store.upsert(
                    BackupTaskConfig(
                        id = result.id ?: UUID.randomUUID().toString(),
                        name = result.name.trim(),
                        profileId = workspace.profile.id,
                        profileName = workspace.profile.name,
                        sourceKind = result.sourceKind,
                        localTreeUri = result.localTreeUri,
                        localPath = result.localPath.trim(),
                        remoteFolder = result.remoteFolder,
                        direction = result.direction,
                        intervalMinutes = result.intervalMinutes,
                        wifiOnly = result.wifiOnly,
                        syncDeletions = result.syncDeletions,
                        enabled = tasks.firstOrNull { it.id == result.id }?.enabled ?: true,
                        lastRunMillis = tasks.firstOrNull { it.id == result.id }?.lastRunMillis ?: 0L,
                        lastResult = tasks.firstOrNull { it.id == result.id }?.lastResult.orEmpty(),
                        lastSyncedCount = tasks.firstOrNull { it.id == result.id }?.lastSyncedCount ?: 0,
                        lastSkippedCount = tasks.firstOrNull { it.id == result.id }?.lastSkippedCount ?: 0,
                    ),
                )
                BackupWorker.ensureScheduled(appContext)
                editor = null
            },
        )
    }

    if (showLogs) {
        BackupLogDialog(
            logs = logs,
            onDismiss = { showLogs = false },
            onClear = { store.clearLogs() },
        )
    }
}

private fun BackupTaskConfig.toEditor(): BackupEditor = BackupEditor(
    id = id,
    name = name,
    sourceKind = sourceKind,
    localTreeUri = localTreeUri,
    localPath = localPath,
    remoteFolder = remoteFolder,
    direction = direction,
    intervalMinutes = intervalMinutes,
    wifiOnly = wifiOnly,
    syncDeletions = syncDeletions,
)

@Composable
private fun BackupTaskCard(
    task: BackupTaskConfig,
    syncing: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSyncNow: () -> Unit,
) {
    LanStashCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(task.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    directionLabel(task.direction),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Switch(checked = task.enabled, onCheckedChange = onToggle)
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                R.string.backup_task_source,
                when {
                    task.localPath.isNotBlank() -> task.localPath
                    task.sourceKind == BackupSourceKind.FOLDER -> stringResource(R.string.backup_source_folder)
                    else -> stringResource(R.string.backup_source_images)
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(R.string.backup_task_remote, task.remoteFolder),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(R.string.backup_task_interval, intervalLabel(task.intervalMinutes)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(
                R.string.backup_task_last,
                statusLabel(task.lastResult),
                task.lastSyncedCount,
                task.lastSkippedCount,
                formatRunTime(task.lastRunMillis),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.backup_edit), style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(onClick = onSyncNow, enabled = !syncing, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    if (syncing) stringResource(R.string.backup_syncing) else stringResource(R.string.backup_sync_now),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun BackupEditorDialog(
    editor: BackupEditor,
    onChange: (BackupEditor) -> Unit,
    hasImagePermission: Boolean,
    hasAllFilesAccess: Boolean,
    onDismiss: () -> Unit,
    onPickFolder: () -> Unit,
    onPickRemote: () -> Unit,
    onRequestImagePermission: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onSave: (BackupEditor) -> Unit,
) {
    val draft = editor
    LanStashModalDialog(
        onDismiss = onDismiss,
        title = stringResource(if (editor.id == null) R.string.backup_add else R.string.backup_edit),
        subtitle = stringResource(R.string.backup_editor_hint),
        scrollContent = true,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelMedium)
                }
                Button(onClick = { onSave(draft) }, modifier = Modifier.weight(1.4f)) {
                    Text(stringResource(R.string.action_save), style = MaterialTheme.typography.labelMedium)
                }
            }
        },
    ) {
        LanStashDialogTextField(
            value = draft.name,
            onValueChange = { onChange(draft.copy(name = it)) },
            label = stringResource(R.string.backup_field_name),
            placeholder = stringResource(R.string.backup_field_name_hint),
        )

        Text(stringResource(R.string.backup_source), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = draft.sourceKind == BackupSourceKind.FOLDER,
                onClick = { onChange(draft.copy(sourceKind = BackupSourceKind.FOLDER)) },
                label = { Text(stringResource(R.string.backup_source_folder)) },
                leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
            FilterChip(
                selected = draft.sourceKind == BackupSourceKind.DEVICE_IMAGES,
                onClick = { onChange(draft.copy(sourceKind = BackupSourceKind.DEVICE_IMAGES)) },
                label = { Text(stringResource(R.string.backup_source_images)) },
                leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
        // 手机目录：常用一级公共目录直接以文件系统路径选取，不再受系统目录选择器「只能选子目录」的限制。
        Text(stringResource(R.string.backup_local_location), style = MaterialTheme.typography.labelLarge)
        Text(
            text = stringResource(
                if (draft.sourceKind == BackupSourceKind.FOLDER) {
                    R.string.backup_local_hint_folder
                } else {
                    R.string.backup_local_hint_images
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!hasAllFilesAccess) {
            OutlinedButton(onClick = onRequestAllFilesAccess, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.backup_all_files_permission), style = MaterialTheme.typography.labelMedium)
            }
        }
        val currentLocal = when {
            draft.localPath.isNotBlank() -> draft.localPath
            draft.localTreeUri.isNotBlank() -> stringResource(R.string.backup_folder_selected)
            draft.sourceKind == BackupSourceKind.DEVICE_IMAGES -> stringResource(R.string.backup_images_all)
            else -> stringResource(R.string.backup_local_none)
        }
        Text(
            text = stringResource(R.string.backup_local_value, currentLocal),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        COMMON_DIRS.chunked(3).forEach { group ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                group.forEach { dir ->
                    val path = phonePath(dir.relative)
                    FilterChip(
                        selected = draft.localPath == path,
                        onClick = { onChange(draft.copy(localPath = path, localTreeUri = "")) },
                        label = { Text(stringResource(dir.labelRes), maxLines = 1) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        LanStashDialogTextField(
            value = draft.localPath,
            onValueChange = { onChange(draft.copy(localPath = it, localTreeUri = "")) },
            label = stringResource(R.string.backup_custom_path),
            placeholder = stringResource(R.string.backup_custom_path_hint),
        )
        OutlinedButton(onClick = onPickFolder, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.backup_pick_system_folder),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (draft.sourceKind == BackupSourceKind.DEVICE_IMAGES && draft.localPath.isBlank()) {
            OutlinedButton(
                onClick = onRequestImagePermission,
                enabled = !hasImagePermission,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (hasImagePermission) stringResource(R.string.backup_permission_granted)
                    else stringResource(R.string.backup_permission_needed),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        Text(stringResource(R.string.backup_remote), style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = {
            // 打开目录选择器时先把当前草稿同步到外层，关闭后能带回选择结果。
            onPickRemote()
        }, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.backup_remote_value, draft.remoteFolder),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Text(stringResource(R.string.backup_direction), style = MaterialTheme.typography.labelLarge)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BackupDirection.entries.forEach { direction ->
                FilterChip(
                    selected = draft.direction == direction,
                    onClick = { onChange(draft.copy(direction = direction)) },
                    label = { Text(directionLabel(direction)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Text(stringResource(R.string.backup_interval), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            INTERVALS.take(3).forEach { minutes ->
                FilterChip(
                    selected = draft.intervalMinutes == minutes,
                    onClick = { onChange(draft.copy(intervalMinutes = minutes)) },
                    label = { Text(intervalLabel(minutes)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            INTERVALS.drop(3).forEach { minutes ->
                FilterChip(
                    selected = draft.intervalMinutes == minutes,
                    onClick = { onChange(draft.copy(intervalMinutes = minutes)) },
                    label = { Text(intervalLabel(minutes)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.backup_wifi_only),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = draft.wifiOnly, onCheckedChange = { onChange(draft.copy(wifiOnly = it)) })
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.backup_sync_deletions), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.backup_sync_deletions_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = draft.syncDeletions, onCheckedChange = { onChange(draft.copy(syncDeletions = it)) })
        }
    }
}

/** 同步即时记录：每次手动或后台运行都留下时间、统计与文件级明细。 */
@Composable
private fun BackupLogDialog(
    logs: List<BackupRunLog>,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
) {
    LanStashModalDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.backup_logs_title),
        subtitle = stringResource(R.string.backup_logs_hint),
        scrollContent = true,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onClear,
                    enabled = logs.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.backup_logs_clear), style = MaterialTheme.typography.labelMedium)
                }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_close), style = MaterialTheme.typography.labelMedium)
                }
            }
        },
    ) {
        if (logs.isEmpty()) {
            Text(
                stringResource(R.string.backup_logs_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            logs.take(60).forEach { log ->
                LanStashCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Text(log.taskName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${formatRunTime(log.atMillis)} · ${statusLabel(log.status)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(
                            R.string.backup_log_summary,
                            log.uploaded, log.downloaded, log.deleted, log.skipped, log.failed,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    log.details.take(8).forEach { detail ->
                        Text(
                            detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (log.details.size > 8) {
                        Text(
                            stringResource(R.string.backup_log_more, log.details.size - 8),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun directionLabel(direction: BackupDirection): String = stringResource(
    when (direction) {
        BackupDirection.UPLOAD_ONLY -> R.string.backup_direction_upload
        BackupDirection.DOWNLOAD_ONLY -> R.string.backup_direction_download
        BackupDirection.BIDIRECTIONAL -> R.string.backup_direction_both
    },
)

@Composable
private fun statusLabel(raw: String): String {
    if (raw.isBlank()) return stringResource(R.string.backup_status_never)
    val status = runCatching { BackupRunStatus.valueOf(raw) }.getOrNull()
    return stringResource(
        when (status) {
            BackupRunStatus.SUCCESS -> R.string.backup_status_success
            BackupRunStatus.PARTIAL -> R.string.backup_status_partial
            BackupRunStatus.SKIPPED_WIFI -> R.string.backup_status_wifi
            BackupRunStatus.NO_PERMISSION -> R.string.backup_status_permission
            BackupRunStatus.NOT_CONNECTED -> R.string.backup_status_disconnected
            BackupRunStatus.REMOTE_ERROR -> R.string.backup_status_error
            null -> R.string.backup_status_never
        },
    )
}

@Composable
private fun intervalLabel(minutes: Int): String = when (minutes) {
    15 -> stringResource(R.string.backup_interval_15m)
    30 -> stringResource(R.string.backup_interval_30m)
    60 -> stringResource(R.string.backup_interval_1h)
    180 -> stringResource(R.string.backup_interval_3h)
    360 -> stringResource(R.string.backup_interval_6h)
    1_440 -> stringResource(R.string.backup_interval_1d)
    else -> "$minutes min"
}

private fun formatRunTime(millis: Long): String =
    if (millis <= 0L) "--" else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
