package com.hang.mynas.feature.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hang.mynas.R
import com.hang.mynas.core.designsystem.LanStashCard
import com.hang.mynas.core.session.ConnectedWorkspace
import com.hang.mynas.feature.monitor.data.MonitorRepository
import com.hang.mynas.feature.monitor.data.MonitorSnapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** 单个指标卡片：监控页网格使用。 */
@Composable
internal fun MonitorMetricCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    LanStashCard(modifier = modifier, contentPadding = PaddingValues(14.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

private val MINI_CARD_HEIGHT = 88.dp

/** 一个监控模块：统一外层卡片、标题与内容间距，便于把指标分割成多个模块。 */
@Composable
internal fun MonitorSectionCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    LanStashCard(modifier = modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(text = title, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** 固定高度的小指标卡：同一行内所有卡片尺寸完全一致。 */
@Composable
internal fun MonitorMiniCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    LanStashCard(
        modifier = modifier.height(MINI_CARD_HEIGHT),
        contentPadding = PaddingValues(12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 首页「状态监控」实时读数小组件：沿用首页功能卡骨架，独立轻量轮询，点击可进入完整监控页。 */
@Composable
internal fun MonitorWidgetCard(
    workspace: ConnectedWorkspace,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repository = remember(workspace.owner) { MonitorRepository(workspace) }
    var snapshot by remember(workspace.owner) { mutableStateOf(MonitorSnapshot()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(workspace.owner, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                snapshot = try {
                    repository.loadWidget()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    MonitorSnapshot()
                }
                delay(WIDGET_POLL_MS)
            }
        }
    }
    val onlineLabel = stringResource(if (snapshot.online) R.string.monitor_online else R.string.monitor_offline)
    val cpuLabel = stringResource(R.string.monitor_cpu)
    val memoryLabel = stringResource(R.string.monitor_memory)
    val rxLabel = stringResource(R.string.monitor_rx)
    val txLabel = stringResource(R.string.monitor_tx)
    // 与首页功能小组件的 MONITOR 主色保持一致，避免同一模块两种蓝。
    val accent = Color(0xFF0A84FF)
    val statusColor = if (snapshot.online) RxColor else Color(0xFF94A3B8)

    LanStashCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 头部与功能小组件一致：34dp 圆形图标底 + 标题 + 描述，右侧为在线状态点。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.14f),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Outlined.MonitorHeart,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.monitor_title),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.settings_monitor_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(shape = CircleShape, color = statusColor, modifier = Modifier.size(8.dp)) {}
                Spacer(Modifier.width(6.dp))
                Text(
                    text = onlineLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            // 四格读数：与功能卡同圆角、同淡色块、同排版节奏，无数据时结构不变以免跳动。
            Row(
                modifier = Modifier.fillMaxWidth().height(44.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WidgetMetric(cpuLabel, if (snapshot.hasData) formatPercent(snapshot.cpuPercent) else "--", CpuColor, Modifier.weight(1f))
                WidgetMetric(memoryLabel, if (snapshot.hasData) formatPercent(snapshot.memoryPercent) else "--", MemoryColor, Modifier.weight(1f))
                WidgetMetric(rxLabel, if (snapshot.hasData) formatSpeed(snapshot.networkRxBytesPerSec) else "--", RxColor, Modifier.weight(1f))
                WidgetMetric(txLabel, if (snapshot.hasData) formatSpeed(snapshot.networkTxBytesPerSec) else "--", TxColor, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun WidgetMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val WIDGET_POLL_MS = 10_000L
