package com.hang.mynas

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hang.mynas.core.designsystem.AppToastController
import com.hang.mynas.core.designsystem.LanStashToastOverlay
import com.hang.mynas.core.designsystem.LocalToastController
import com.hang.mynas.core.model.MutationResult
import com.hang.mynas.core.model.WorkspaceSection
import com.hang.mynas.core.network.NetworkRouteMonitor
import com.hang.mynas.core.notifications.AppNotificationCenter
import com.hang.mynas.core.notifications.ChatNotificationWatcher
import com.hang.mynas.core.session.SessionManager
import com.hang.mynas.core.tasks.WorkspaceTask
import com.hang.mynas.core.tasks.WorkspaceTaskKind
import com.hang.mynas.core.tasks.WorkspaceTaskStatus
import com.hang.mynas.core.ui.KeepAliveTabHost
import com.hang.mynas.core.ui.NasFolderPickerDialog
import com.hang.mynas.core.ui.resolveDisplayFilename
import com.hang.mynas.core.update.AppUpdateManager
import com.hang.mynas.feature.auth.LoginScreen
import com.hang.mynas.feature.chat.ui.ChatScreen
import com.hang.mynas.feature.containers.ui.ContainersScreen
import com.hang.mynas.feature.downloads.ui.DownloadsScreen
import com.hang.mynas.feature.files.data.FileStationRepository
import com.hang.mynas.feature.backup.ui.BackupScreen
import com.hang.mynas.feature.dashboard.ui.DashboardScreen
import com.hang.mynas.feature.monitor.ui.MonitorScreen
import com.hang.mynas.feature.files.ui.FilesScreen
import com.hang.mynas.feature.nas.ui.NasAdminScreen
import com.hang.mynas.feature.photos.ui.PhotosScreen
import com.hang.mynas.feature.settings.AppSettingsStore
import com.hang.mynas.feature.settings.SettingsScreen
import com.hang.mynas.feature.shell.AdaptiveShellScreen
import com.hang.mynas.feature.vms.ui.VmmScreen
import com.hang.mynas.ui.theme.LanStashTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LanStashHostViewModel(
    appContext: Context,
    val sessionManager: SessionManager,
    val settingsStore: AppSettingsStore,
) : ViewModel() {
    val chatNotificationWatcher = ChatNotificationWatcher()

    private val networkRouteMonitor = NetworkRouteMonitor(
        context = appContext,
        onImmediateTransportChange = { state ->
            sessionManager.transferCoordinator?.onNetworkTransportChanged(
                newState = state,
                allowAutoResume = false,
            )
        },
        onNetworkSettled = { state ->
            sessionManager.reevaluateConnectedRoutes(state)
            sessionManager.transferCoordinator?.onNetworkTransportChanged(
                newState = state,
                allowAutoResume = true,
            )
        },
    )

    init {
        AppNotificationCenter.ensureChannels(appContext)
        sessionManager.transferCoordinator?.isCellularWarningEnabled = {
            settingsStore.state.value.cellularDataWarningEnabled
        }
        networkRouteMonitor.start()
    }

    override fun onCleared() {
        networkRouteMonitor.stop()
        super.onCleared()
    }
}

class MainActivity : AppCompatActivity() {
    private val pendingShareUris = mutableStateOf<List<Uri>>(emptyList())
    private val pendingNotificationRoute = mutableStateOf<Pair<String, String?>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureIncomingIntent(intent)
        val appContext = applicationContext
        com.hang.mynas.feature.backup.data.BackupWorker.ensureScheduled(appContext)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LanStashHostViewModel(
                    appContext = appContext,
                    sessionManager = SessionManager(appContext),
                    settingsStore = AppSettingsStore(appContext),
                ) as T
        }
        setContent {
            val host: LanStashHostViewModel = viewModel(factory = factory)
            LanStashRootApp(
                host = host,
                sharedUris = pendingShareUris.value,
                onClearSharedUris = { pendingShareUris.value = emptyList() },
                notificationRoute = pendingNotificationRoute.value,
                onClearNotificationRoute = { pendingNotificationRoute.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingIntent(intent)
    }

    private fun captureIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val destination = intent.getStringExtra(AppNotificationCenter.EXTRA_OPEN_DESTINATION)
        if (!destination.isNullOrBlank()) {
            val profileId = intent.getStringExtra(AppNotificationCenter.EXTRA_PROFILE_ID)
            pendingNotificationRoute.value = destination to profileId
            intent.removeExtra(AppNotificationCenter.EXTRA_OPEN_DESTINATION)
            intent.removeExtra(AppNotificationCenter.EXTRA_PROFILE_ID)
        }
        val extracted = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(readStreamExtra(intent))
            Intent.ACTION_SEND_MULTIPLE -> readStreamExtras(intent)
            else -> emptyList()
        }
        if (extracted.isNotEmpty()) {
            pendingShareUris.value = extracted
        }
    }

    @Suppress("DEPRECATION")
    private fun readStreamExtra(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    @Suppress("DEPRECATION")
    private fun readStreamExtras(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
}

@Composable
private fun LanStashRootApp(
    host: LanStashHostViewModel,
    sharedUris: List<Uri>,
    onClearSharedUris: () -> Unit,
    notificationRoute: Pair<String, String?>?,
    onClearNotificationRoute: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by host.settingsStore.state.collectAsState()
    val uiState by host.sessionManager.state.collectAsState()
    val scope = rememberCoroutineScope()
    val toastController = remember { AppToastController() }
    var openTaskCenterSignal by remember { mutableIntStateOf(0) }
    var isAppForeground by remember { mutableStateOf(true) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isAppForeground = true
                Lifecycle.Event.ON_STOP -> isAppForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        host.sessionManager.restoreInitialConnection()
        AppUpdateManager.triggerInitialSilentCheck()
    }

    // 首次登录进入工作区时在 Android 13+ 温和申请一次通知权限，便于显示任务进度与新消息提醒；后续可在设置-权限管理中随时开关。
    LaunchedEffect(uiState.activeWorkspace != null) {
        if (uiState.activeWorkspace != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !AppNotificationCenter.areNotificationsPermitted(context)
        ) {
            val prefs = context.getSharedPreferences("lanstash_notification_prefs", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("initial_prompted_v1", false)) {
                prefs.edit().putBoolean("initial_prompted_v1", true).apply()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // 处理点击状态栏通知直达任务中心或聊天页。
    LaunchedEffect(notificationRoute, uiState.workspaces.keys) {
        val route = notificationRoute ?: return@LaunchedEffect
        if (uiState.workspaces.isEmpty()) return@LaunchedEffect
        val (dest, targetProfileId) = route
        if (!targetProfileId.isNullOrBlank() && uiState.workspaces.containsKey(targetProfileId)) {
            host.sessionManager.switchToConnectedProfile(targetProfileId)
        }
        when (dest) {
            AppNotificationCenter.DEST_TASKS -> openTaskCenterSignal++
            AppNotificationCenter.DEST_CHAT -> host.sessionManager.selectSection(WorkspaceSection.CHAT)
        }
        onClearNotificationRoute()
    }

    // 前台运行期间每 4 分钟对所有已连接 NAS 发送轻量保活，确保多机同时在线不超时断开。
    LaunchedEffect(uiState.workspaces.keys) {
        if (uiState.workspaces.isEmpty()) return@LaunchedEffect
        while (true) {
            delay(4L * 60_000L)
            host.sessionManager.keepAliveAllConnectedWorkspaces()
        }
    }

    // 轻量轮询已连接 NAS 的消息频道未读增量，发现新消息时在系统状态栏弹出提醒。
    LaunchedEffect(uiState.workspaces.keys) {
        if (uiState.workspaces.isEmpty()) return@LaunchedEffect
        while (true) {
            val currentState = host.sessionManager.state.value
            val workspacesSnapshot = currentState.workspaces.values.toList()
            workspacesSnapshot.forEach { ws ->
                if (ws.isModuleAllowed(WorkspaceSection.CHAT)) {
                    val suppress = isAppForeground &&
                        currentState.activeProfileId == ws.profile.id &&
                        currentState.selectedSection == WorkspaceSection.CHAT
                    host.chatNotificationWatcher.pollWorkspace(
                        context = context,
                        workspace = ws,
                        suppressNotification = suppress,
                    )
                }
            }
            delay(20_000L)
        }
    }

    LanStashTheme(mode = settings.appearanceMode) {
        CompositionLocalProvider(LocalToastController provides toastController) {
            Box(modifier = Modifier.fillMaxSize()) {
                val activeWorkspace = uiState.activeWorkspace
                if (activeWorkspace == null || uiState.showAddNasForm) {
                    LoginScreen(
                        sessionManager = host.sessionManager,
                        settingsStore = host.settingsStore,
                        uiState = uiState,
                        canDismiss = activeWorkspace != null,
                        onDismiss = { host.sessionManager.closeAddNasForm() },
                    )
                } else {
                    AdaptiveShellScreen(
                        sessionManager = host.sessionManager,
                        uiState = uiState,
                        workspace = activeWorkspace,
                        settingsStore = host.settingsStore,
                        openTaskCenterSignal = openTaskCenterSignal,
                    ) { section, workspace ->
                        val otherWorkspaces = uiState.workspaces.values.filter { it.profile.id != workspace.profile.id }
                        KeepAliveTabHost(
                            scopeKey = workspace.owner,
                            activeKey = section,
                        ) { tab ->
                            when (tab) {
                                WorkspaceSection.DASHBOARD -> DashboardScreen(
                                    workspace = workspace,
                                    settingsStore = host.settingsStore,
                                    onOpenSection = { host.sessionManager.selectSection(it) },
                                )
                                WorkspaceSection.MONITOR -> MonitorScreen(workspace = workspace)
                                WorkspaceSection.BACKUP -> BackupScreen(
                                    workspace = workspace,
                                    sessionManager = host.sessionManager,
                                )
                                WorkspaceSection.FILES -> FilesScreen(
                                    workspace = workspace,
                                    otherWorkspaces = otherWorkspaces,
                                    taskCenter = host.sessionManager.taskCenter,
                                    transferCoordinator = host.sessionManager.transferCoordinator,
                                    settingsStore = host.settingsStore,
                                    savedProfiles = uiState.profiles,
                                    connectedWorkspaces = uiState.workspaces,
                                    onConnectProfile = { profile -> host.sessionManager.ensureProfileConnectedInBackground(profile) },
                                )
                                WorkspaceSection.PHOTOS -> PhotosScreen(
                                    workspace = workspace,
                                    taskCenter = host.sessionManager.taskCenter,
                                    settingsStore = host.settingsStore,
                                )
                                WorkspaceSection.CHAT -> ChatScreen(workspace = workspace)
                                WorkspaceSection.DOWNLOADS -> DownloadsScreen(workspace = workspace)
                                WorkspaceSection.CONTAINERS -> ContainersScreen(workspace = workspace)
                                WorkspaceSection.VMS -> VmmScreen(workspace = workspace)
                                WorkspaceSection.NAS_ADMIN -> NasAdminScreen(
                                    workspace = workspace,
                                    taskCenter = host.sessionManager.taskCenter,
                                )
                                WorkspaceSection.SETTINGS -> SettingsScreen(
                                    settingsStore = host.settingsStore,
                                    workspace = workspace,
                                    connectedCount = uiState.workspaces.size,
                                    onClearCache = { host.sessionManager.clearActiveWorkspaceCache() },
                                    onSignOut = { scope.launch { host.sessionManager.signOut(workspace.profile.id) } },
                                    onOpenSection = { host.sessionManager.selectSection(it) },
                                    onManageDevices = { host.sessionManager.openAddNasForm() },
                                )
                            }
                        }
                    }

                    if (sharedUris.isNotEmpty()) {
                        NasFolderPickerDialog(
                            workspace = activeWorkspace,
                            title = stringResource(R.string.share_choose_upload_folder, sharedUris.size),
                            onSelect = { destPath ->
                                val urisToUpload = sharedUris
                                onClearSharedUris()
                                val coordinator = host.sessionManager.transferCoordinator
                                if (coordinator != null) {
                                    coordinator.enqueueUploads(
                                        workspace = activeWorkspace,
                                        uris = urisToUpload,
                                        destinationFolder = destPath,
                                    )
                                } else {
                                    val repo = FileStationRepository(activeWorkspace)
                                    urisToUpload.forEach { uri ->
                                        scope.launch {
                                            val resolver = context.contentResolver
                                            val name = resolveDisplayFilename(context, uri, fallback = "shared.bin")
                                            val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it >= 0 } ?: 0L
                                            val taskId = host.sessionManager.taskCenter.register(
                                                WorkspaceTask(
                                                    profileId = activeWorkspace.profile.id,
                                                    profileName = activeWorkspace.profile.name,
                                                    kind = WorkspaceTaskKind.UPLOAD,
                                                    title = name,
                                                    detail = destPath,
                                                    totalBytes = size,
                                                ),
                                            )
                                            val result = repo.uploadFile(
                                                destinationFolder = destPath,
                                                filename = name,
                                                contentType = resolver.getType(uri),
                                                contentLength = size,
                                                overwrite = false,
                                                openInputStream = { requireNotNull(resolver.openInputStream(uri)) },
                                                onProgress = { done, total ->
                                                    host.sessionManager.taskCenter.updateProgress(taskId, done, total)
                                                },
                                            )
                                            host.sessionManager.taskCenter.finish(
                                                taskId,
                                                if (result is MutationResult.ConfirmedSuccess) {
                                                    WorkspaceTaskStatus.COMPLETED
                                                } else {
                                                    WorkspaceTaskStatus.FAILED
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                            onDismiss = onClearSharedUris,
                        )
                    }
                }

                LanStashToastOverlay(
                    controller = toastController,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}
