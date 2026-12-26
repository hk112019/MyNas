package com.hang.mynas.feature.dashboard.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import com.hang.mynas.ui.theme.LanStashTheme
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.hang.mynas.R
import com.hang.mynas.core.designsystem.LanStashCard
import com.hang.mynas.core.designsystem.LocalToastController
import com.hang.mynas.core.model.DashboardWidget
import com.hang.mynas.core.model.DashboardWidgetSetting
import com.hang.mynas.core.model.WorkspaceSection
import com.hang.mynas.core.model.enabledDashboardWidgets
import com.hang.mynas.core.session.ConnectedWorkspace
import com.hang.mynas.feature.monitor.ui.MonitorWidgetCard
import com.hang.mynas.feature.settings.AppSettingsStore
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val WIDGET_HEIGHT = 112.dp

/** 兼容较旧 Compose 版本：把局部坐标原点换算成根坐标并构造矩形。 */
private fun androidx.compose.ui.layout.LayoutCoordinates.rootBounds(): Rect {
    val origin = localToRoot(Offset.Zero)
    return Rect(origin, Size(size.width.toFloat(), size.height.toFloat()))
}

/** 一次拖动会话：位移、插入目标与槽位快照只在绘制阶段读取，列表顺序在松手前不变。 */
private data class DragPlan(
    val from: Int = -1,
    val to: Int = -1,
    val rects: Map<Int, Rect> = emptyMap(),
)

private class DragSession {
    val offsetX = mutableStateOf(0f)
    val offsetY = mutableStateOf(0f)
    val plan = mutableStateOf(DragPlan())
    val shiftX = mutableStateMapOf<Int, Animatable<Float, AnimationVector1D>>()
    val shiftY = mutableStateMapOf<Int, Animatable<Float, AnimationVector1D>>()
}

/** 预览顺序中，原索引 index 在「把 from 项插入 to 位置」之后所处的新索引。 */
private fun previewIndex(index: Int, from: Int, to: Int): Int {
    val afterRemoval = if (index > from) index - 1 else index
    return if (afterRemoval >= to) afterRemoval + 1 else afterRemoval
}

/** 首页：连接状态卡 + 可开关、可长按拖动排序的功能小组件。 */
@Composable
fun DashboardScreen(
    workspace: ConnectedWorkspace,
    settingsStore: AppSettingsStore,
    onOpenSection: (WorkspaceSection) -> Unit,
) {
    val settings by settingsStore.state.collectAsState()
    val configured = settings.dashboardWidgets
    val configuredState = rememberUpdatedState(configured)
    val toast = LocalToastController.current
    val noPermissionLabel = stringResource(R.string.dash_widget_no_permission)
    var showWidgetEditor by remember { mutableStateOf(false) }

    val ordered = remember { mutableStateListOf<DashboardWidget>() }
    LaunchedEffect(configured) {
        val enabled = enabledDashboardWidgets(configured)
        if (ordered.toList() != enabled) {
            ordered.clear()
            ordered.addAll(enabled)
        }
    }

    val slotRects = remember { mutableStateMapOf<Int, Rect>() }
    var containerOrigin by remember { mutableStateOf(Offset.Zero) }
    val drag = remember { DragSession() }
    var isDragging by remember { mutableStateOf(false) }
    var suppressClick by remember { mutableStateOf(false) }

    fun persistOrder(order: List<DashboardWidget>) {
        val current = configuredState.value
        val visible = order.toSet()
        settingsStore.setDashboardWidgets(
            order.map { DashboardWidgetSetting(it, true) } + current.filter { it.widget !in visible },
        )
    }

    fun consumeSuppressedClick(): Boolean {
        if (!suppressClick) return false
        suppressClick = false
        return true
    }

    LaunchedEffect(ordered.size) {
        slotRects.keys.retainAll(ordered.indices.toSet())
    }

    // 自动补位：拖动目标变化时，其余卡片平滑移动到预览顺序对应的槽位。
    // 位移由 Animatable 在绘制阶段读取，不触发组合重组，因此不会闪烁。
    LaunchedEffect(Unit) {
        snapshotFlow { drag.plan.value }.collect { plan ->
            val rects = plan.rects
            coroutineScope {
                if (plan.from < 0 || plan.to < 0 || rects.isEmpty()) {
                    drag.shiftX.values.forEach { launch { it.animateTo(0f, tween(180)) } }
                    drag.shiftY.values.forEach { launch { it.animateTo(0f, tween(180)) } }
                    return@coroutineScope
                }
                rects.keys.forEach { index ->
                    if (index == plan.from) return@forEach
                    val src = rects[index] ?: return@forEach
                    val dst = rects[previewIndex(index, plan.from, plan.to)] ?: return@forEach
                    val dx = dst.topLeft.x - src.topLeft.x
                    val dy = dst.topLeft.y - src.topLeft.y
                    val animX = drag.shiftX.getOrPut(index) { Animatable(0f) }
                    val animY = drag.shiftY.getOrPut(index) { Animatable(0f) }
                    val spec = spring<Float>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium,
                    )
                    launch { animX.animateTo(dx, spec) }
                    launch { animY.animateTo(dy, spec) }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 连接状态卡：设备身份与在线状态一目了然
        val dark = LanStashTheme.palette.isDark
        val connectionGradient = Brush.linearGradient(
            if (dark) listOf(Color(0xFF19346A), Color(0xFF095261))
            else listOf(Color(0xFF143F9C), Color(0xFF006C79)),
        )
        Surface(shape = MaterialTheme.shapes.large, contentColor = Color.White) {
            Row(
                modifier = Modifier.fillMaxWidth().background(connectionGradient)
                    .drawBehind {
                        val center = Offset(size.width * 0.88f, size.height * 1.12f)
                        for (ring in 1..4) {
                            drawCircle(Color.White.copy(alpha = 0.12f), ring * 30.dp.toPx(),
                                center, style = Stroke(1.dp.toPx()))
                        }
                    }.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.dash_connection_card),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.84f),
                    )
                    Text(
                        workspace.profile.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.padding(top = 8.dp)
                            .background(Color.Black.copy(alpha = 0.2f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.size(7.dp).background(Color(0xFF64F5C2), CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.dash_connected), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Icon(
                    Icons.Outlined.Dns, contentDescription = null,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(18.dp))
                        .padding(13.dp).size(32.dp),
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.dash_widgets), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(R.string.dash_widget_count, ordered.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = { showWidgetEditor = true }) {
                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.dash_edit_widgets), style = MaterialTheme.typography.labelMedium)
            }
        }

        Text(
            text = stringResource(if (isDragging) R.string.dash_drag_active else R.string.dash_drag_hint),
            style = MaterialTheme.typography.bodySmall,
            color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (ordered.isEmpty()) {
            LanStashCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.dash_widgets_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val rows = widgetRows(ordered)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { containerOrigin = it.localToRoot(Offset.Zero) }
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                val rootOffset = containerOrigin + offset
                                val index = slotRects.entries.firstOrNull { it.value.contains(rootOffset) }?.key
                                if (index == null || index !in ordered.indices) return@detectDragGesturesAfterLongPress
                                drag.offsetX.value = 0f
                                drag.offsetY.value = 0f
                                // 一次性槽位快照：拖动期间布局不变，补位只在绘制阶段做动画。
                                drag.plan.value = DragPlan(from = index, to = index, rects = slotRects.toMap())
                                isDragging = true
                            },
                            onDrag = { change, amount ->
                                val from = drag.plan.value.from
                                if (from < 0) return@detectDragGesturesAfterLongPress
                                change.consume()
                                drag.offsetX.value += amount.x
                                drag.offsetY.value += amount.y
                                val fingerRoot = containerOrigin + change.position
                                val nearest = drag.plan.value.rects.entries
                                    .filter { it.key != from }
                                    .minByOrNull { (fingerRoot - it.value.center).getDistanceSquared() }
                                    ?.key
                                if (nearest != null && nearest != drag.plan.value.to) {
                                    drag.plan.value = drag.plan.value.copy(to = nearest)
                                }
                            },
                            onDragEnd = {
                                val plan = drag.plan.value
                                val from = plan.from
                                val to = plan.to
                                if (from >= 0 && to >= 0 && to != from && from in ordered.indices) {
                                    val item = ordered.removeAt(from)
                                    ordered.add(to.coerceIn(0, ordered.size), item)
                                    persistOrder(ordered.toList())
                                    suppressClick = true
                                }
                                drag.plan.value = DragPlan()
                                drag.offsetX.value = 0f
                                drag.offsetY.value = 0f
                                isDragging = false
                            },
                            onDragCancel = {
                                drag.plan.value = DragPlan()
                                drag.offsetX.value = 0f
                                drag.offsetY.value = 0f
                                isDragging = false
                            },
                        )
                    },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { row ->
                        key(row.first().index) {
                            if (row.size == 1 && row[0].widget == DashboardWidget.MONITOR) {
                                val slot = row[0]
                                key(slot.index) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .zIndex(if (drag.plan.value.from == slot.index) 1f else 0f)
                                            .dragVisuals(drag, slot.index)
                                            .onGloballyPositioned { slotRects[slot.index] = it.rootBounds() },
                                    ) {
                                        MonitorWidgetCard(
                                            workspace = workspace,
                                            modifier = Modifier.height(WIDGET_HEIGHT),
                                            onClick = {
                                                if (consumeSuppressedClick()) return@MonitorWidgetCard
                                                onOpenSection(DashboardWidget.MONITOR.section)
                                            },
                                        )
                                    }
                                }
                            } else {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    row.forEach { slot ->
                                        key(slot.index) {
                                            val allowed = workspace.isModuleAllowed(slot.widget.section)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .zIndex(if (drag.plan.value.from == slot.index) 1f else 0f)
                                                    .dragVisuals(drag, slot.index)
                                                    .onGloballyPositioned { slotRects[slot.index] = it.rootBounds() },
                                            ) {
                                                DashboardWidgetCard(
                                                    widget = slot.widget,
                                                    enabled = allowed,
                                                    modifier = Modifier.height(WIDGET_HEIGHT),
                                                    onClick = {
                                                        if (consumeSuppressedClick()) return@DashboardWidgetCard
                                                        if (allowed) onOpenSection(slot.widget.section)
                                                        else toast.showError(noPermissionLabel)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                    if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showWidgetEditor) {
        DashboardWidgetCustomizeSubPage(
            settingsStore = settingsStore,
            onBack = { showWidgetEditor = false },
        )
    }
}

/** 拖动反馈全部在绘制阶段完成：手指跟随、自动补位位移、目标槽位描边高亮，不触发重组。 */
private fun Modifier.dragVisuals(drag: DragSession, index: Int): Modifier = this
    .graphicsLayer {
        val active = drag.plan.value.from == index
        translationX = if (active) drag.offsetX.value else drag.shiftX[index]?.value ?: 0f
        translationY = if (active) drag.offsetY.value else drag.shiftY[index]?.value ?: 0f
        scaleX = if (active) 1.04f else 1f
        scaleY = if (active) 1.04f else 1f
        alpha = if (active) 0.92f else 1f
    }
    .drawBehind {
        val plan = drag.plan.value
        if (plan.from != -1 && plan.to == index && plan.from != index) {
            val radius = CornerRadius(18.dp.toPx())
            drawRoundRect(color = Color(0xFF00A8FF).copy(alpha = 0.18f), cornerRadius = radius)
            drawRoundRect(color = Color(0xFF00A8FF), cornerRadius = radius, style = Stroke(2.dp.toPx()))
        }
    }

private data class WidgetSlot(val widget: DashboardWidget, val index: Int)

/** 监控小组件独占整行，其余小组件按顺序两两成行；拖动命中仍使用线性索引。 */
private fun widgetRows(widgets: List<DashboardWidget>): List<List<WidgetSlot>> = buildList {
    val pending = mutableListOf<WidgetSlot>()
    widgets.forEachIndexed { index, widget ->
        val slot = WidgetSlot(widget, index)
        if (widget == DashboardWidget.MONITOR) {
            if (pending.isNotEmpty()) {
                add(pending.toList())
                pending.clear()
            }
            add(listOf(slot))
        } else {
            pending.add(slot)
            if (pending.size == 2) {
                add(pending.toList())
                pending.clear()
            }
        }
    }
    if (pending.isNotEmpty()) add(pending.toList())
}

@Composable
private fun DashboardWidgetCard(
    widget: DashboardWidget,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color = dashboardWidgetColor(widget)
    LanStashCard(
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.55f),
        contentPadding = PaddingValues(14.dp),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(shape = RoundedCornerShape(11.dp), color = color.copy(alpha = 0.14f), modifier = Modifier.size(34.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = dashboardWidgetIcon(widget),
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column {
                Text(
                    text = dashboardWidgetTitle(widget),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = dashboardWidgetDescription(widget),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
