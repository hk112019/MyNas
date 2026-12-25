package com.hang.mynas.feature.dashboard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hang.mynas.R
import com.hang.mynas.core.designsystem.LanStashCard
import com.hang.mynas.core.designsystem.LanStashSubPage
import com.hang.mynas.core.model.DEFAULT_DASHBOARD_WIDGET_SETTINGS
import com.hang.mynas.core.model.DashboardWidgetSetting
import com.hang.mynas.feature.settings.AppSettingsStore

/**
 * 首页小组件自定义全屏子页面：
 * - 开关控制每个小组件是否出现在首页；
 * - 上移 / 下移控制首页排列顺序；
 * - 所有改动实时写入本机设置，返回首页立即生效。
 */
@Composable
fun DashboardWidgetCustomizeSubPage(
    settingsStore: AppSettingsStore,
    onBack: () -> Unit,
) {
    val settings by settingsStore.state.collectAsState()
    var draft by remember { mutableStateOf(settings.dashboardWidgets) }

    fun persist(next: List<DashboardWidgetSetting>) {
        draft = next
        settingsStore.setDashboardWidgets(next)
    }

    val enabledCount = draft.count { it.enabled }
    val upLabel = stringResource(R.string.settings_nav_move_up)
    val downLabel = stringResource(R.string.settings_nav_move_down)

    LanStashSubPage(
        title = stringResource(R.string.dash_widget_editor_title),
        onBack = onBack,
        trailingAction = {
            TextButton(onClick = { persist(DEFAULT_DASHBOARD_WIDGET_SETTINGS) }) {
                Text(stringResource(R.string.settings_nav_reset))
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                    Text(
                        text = stringResource(R.string.dash_widget_editor_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.dash_widget_editor_permission_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.dash_widget_editor_enabled_count, enabledCount, draft.size),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            items(draft.size, key = { draft[it].widget.name }) { index ->
                val setting = draft[index]
                val widget = setting.widget
                LanStashCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = dashboardWidgetIcon(widget),
                            contentDescription = null,
                            tint = dashboardWidgetColor(widget),
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = dashboardWidgetTitle(widget),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = setting.enabled,
                            onCheckedChange = { enabled ->
                                val next = draft.toMutableList()
                                next[index] = setting.copy(enabled = enabled)
                                persist(next)
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = dashboardWidgetDescription(widget),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            enabled = index > 0,
                            onClick = {
                                val next = draft.toMutableList()
                                val item = next.removeAt(index)
                                next.add(index - 1, item)
                                persist(next)
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Outlined.ArrowUpward,
                                contentDescription = upLabel,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            enabled = index < draft.lastIndex,
                            onClick = {
                                val next = draft.toMutableList()
                                val item = next.removeAt(index)
                                next.add(index + 1, item)
                                persist(next)
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Outlined.ArrowDownward,
                                contentDescription = downLabel,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.size(8.dp)) }
        }
    }
}
