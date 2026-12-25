package com.hang.mynas.feature.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hang.mynas.R
import com.hang.mynas.core.designsystem.LanStashCard
import com.hang.mynas.core.session.ConnectedWorkspace

/** 状态监控：按性能 / 网络 / 存储 / 系统信息 / 下载总览分割成模块，圆环与折线展示读数。 */
@Composable
fun MonitorScreen(workspace: ConnectedWorkspace) {
    val viewModel: MonitorViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    LaunchedEffect(workspace.owner) { viewModel.attach(workspace) }
    DisposableEffect(Unit) { onDispose { viewModel.stopPolling() } }
    val snapshot = state.snapshot
    val teal = Color(0xFF00A8B5)
    val pink = Color(0xFFFF4F79)
    val amber = Color(0xFFD9820B)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.monitor_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${stringResource(R.string.monitor_nas_status)} · ${workspace.profile.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { viewModel.refresh() }) {
                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.action_refresh))
            }
        }

        if (state.isLoading && !state.hasLoaded) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        }

        if (!snapshot.hasData) {
            LanStashCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.monitor_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.monitor_admin_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            // 模块一：性能（CPU / 内存圆环 + 系统读数 + 采样折线）
            MonitorSectionCard(
                title = stringResource(R.string.monitor_section_performance),
                icon = Icons.Outlined.MonitorHeart,
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    MetricRing(
                        label = stringResource(R.string.monitor_cpu),
                        percent = (snapshot.cpuPercent ?: 0) / 100f,
                        accent = CpuColor,
                        modifier = Modifier.weight(1f),
                    )
                    MetricRing(
                        label = stringResource(R.string.monitor_memory),
                        percent = (snapshot.memoryPercent ?: 0) / 100f,
                        accent = MemoryColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_temp),
                        value = snapshot.temperatureCelsius?.let { "$it °C" } ?: stringResource(R.string.monitor_not_configured),
                        accent = pink,
                        modifier = Modifier.weight(1f),
                    )
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_uptime),
                        value = snapshot.uptimeText.ifBlank { stringResource(R.string.monitor_not_configured) },
                        accent = amber,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_services),
                        value = stringResource(if (snapshot.online) R.string.monitor_online else R.string.monitor_offline),
                        accent = RxColor,
                        modifier = Modifier.weight(1f),
                    )
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_swap),
                        value = formatPercent(snapshot.swapPercent),
                        accent = MemoryColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.monitor_network_chart),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                MonitorTrendChart(
                    samples = state.history,
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(R.string.monitor_cpu), style = MaterialTheme.typography.labelSmall, color = CpuColor)
                    Text(stringResource(R.string.monitor_memory), style = MaterialTheme.typography.labelSmall, color = MemoryColor)
                }
            }

            // 模块二：网络（统一尺寸读数卡 + 上下行折线）
            MonitorSectionCard(
                title = stringResource(R.string.monitor_network),
                icon = Icons.Outlined.Router,
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_rx),
                        value = formatSpeed(snapshot.networkRxBytesPerSec),
                        accent = RxColor,
                        modifier = Modifier.weight(1f),
                    )
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_tx),
                        value = formatSpeed(snapshot.networkTxBytesPerSec),
                        accent = TxColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.monitor_network_trend),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                NetworkTrendChart(
                    samples = state.history,
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(R.string.monitor_rx), style = MaterialTheme.typography.labelSmall, color = RxColor)
                    Text(stringResource(R.string.monitor_tx), style = MaterialTheme.typography.labelSmall, color = TxColor)
                }
            }

            // 模块三：存储（占用圆环 + 容量说明）
            MonitorSectionCard(
                title = stringResource(R.string.monitor_storage),
                icon = Icons.Outlined.Storage,
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val ratio = if (snapshot.totalStorageBytes > 0) {
                        snapshot.usedStorageBytes.toFloat() / snapshot.totalStorageBytes.toFloat()
                    } else 0f
                    MetricRing(
                        label = stringResource(R.string.monitor_storage),
                        percent = ratio,
                        accent = teal,
                        modifier = Modifier.weight(1f),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(
                                R.string.monitor_storage_used_of,
                                formatBytes(snapshot.usedStorageBytes),
                                formatBytes(snapshot.totalStorageBytes),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(
                                R.string.monitor_storage_free,
                                formatBytes(snapshot.totalStorageBytes - snapshot.usedStorageBytes),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 模块四：系统信息
            MonitorSectionCard(
                title = stringResource(R.string.monitor_section_system),
                icon = Icons.Outlined.Info,
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_model),
                        value = snapshot.model.ifBlank { stringResource(R.string.monitor_not_configured) },
                        accent = CpuColor,
                        modifier = Modifier.weight(1f),
                    )
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_services),
                        value = stringResource(if (snapshot.online) R.string.monitor_online else R.string.monitor_offline),
                        accent = RxColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_uptime),
                        value = snapshot.uptimeText.ifBlank { stringResource(R.string.monitor_not_configured) },
                        accent = amber,
                        modifier = Modifier.weight(1f),
                    )
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_temp),
                        value = snapshot.temperatureCelsius?.let { "$it °C" } ?: stringResource(R.string.monitor_not_configured),
                        accent = pink,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 模块五：下载总览
            MonitorSectionCard(
                title = stringResource(R.string.monitor_downloads),
                icon = Icons.Outlined.Download,
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_dl_total),
                        value = formatSpeed(snapshot.downloadSpeedBytes),
                        accent = RxColor,
                        modifier = Modifier.weight(1f),
                    )
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_up_total),
                        value = formatSpeed(snapshot.uploadSpeedBytes),
                        accent = TxColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_active_tasks),
                        value = snapshot.activeTasks.toString(),
                        accent = CpuColor,
                        modifier = Modifier.weight(1f),
                    )
                    MonitorMiniCard(
                        label = stringResource(R.string.monitor_storage_available),
                        value = formatBytes(snapshot.totalStorageBytes - snapshot.usedStorageBytes),
                        accent = teal,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
