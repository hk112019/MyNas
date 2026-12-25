package com.hang.mynas.feature.monitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hang.mynas.feature.monitor.data.MonitorSample
import java.util.Locale
import kotlin.math.max

internal val CpuColor = Color(0xFF0A84FF)
internal val MemoryColor = Color(0xFF8B5CF6)
internal val RxColor = Color(0xFF1E8E4E)
internal val TxColor = Color(0xFFD9820B)

internal fun formatPercent(value: Int?): String = value?.let { "$it%" } ?: "--"

internal fun formatSpeed(bytesPerSec: Long): String {
    val value = max(0L, bytesPerSec).toDouble()
    return when {
        value >= 1_000_000_000.0 -> String.format(Locale.US, "%.1f GB/s", value / 1_000_000_000.0)
        value >= 1_000_000.0 -> String.format(Locale.US, "%.1f MB/s", value / 1_000_000.0)
        value >= 1_000.0 -> String.format(Locale.US, "%.1f KB/s", value / 1_000.0)
        else -> "${value.toLong()} B/s"
    }
}

internal fun formatBytes(bytes: Long): String {
    val value = max(0L, bytes).toDouble()
    return when {
        value >= 1_000_000_000_000.0 -> String.format(Locale.US, "%.1f TB", value / 1_000_000_000_000.0)
        value >= 1_000_000_000.0 -> String.format(Locale.US, "%.1f GB", value / 1_000_000_000.0)
        value >= 1_000_000.0 -> String.format(Locale.US, "%.1f MB", value / 1_000_000.0)
        else -> "${value.toLong()} B"
    }
}

/** CPU / 内存最近采样趋势；样本不足时只画基准网格。 */
@Composable
internal fun MonitorTrendChart(
    samples: List<MonitorSample>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val grid = Color(0xFF94A3B8).copy(alpha = 0.28f)
        repeat(3) { index ->
            val y = height * (index + 1) / 4f
            drawLine(grid, Offset(0f, y), Offset(width, y), strokeWidth = 1.dp.toPx())
        }
        if (samples.size < 2) return@Canvas
        val stepX = width / (samples.size - 1).toFloat()

        fun linePath(selector: (MonitorSample) -> Float): Path = Path().apply {
            samples.forEachIndexed { index, sample ->
                val x = index * stepX
                val y = height - (selector(sample) / 100f).coerceIn(0f, 1f) * height
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(linePath { it.cpuPercent }, CpuColor, style = Stroke(2.5.dp.toPx()))
        drawPath(linePath { it.memoryPercent }, MemoryColor, style = Stroke(2.5.dp.toPx()))
    }
}

/** 百分比圆环：用于 CPU / 内存 / 存储占用。 */
@Composable
internal fun MetricRing(
    label: String,
    percent: Float,
    accent: Color,
    modifier: Modifier = Modifier,
    caption: String? = null,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(96.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 9.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    color = Color(0xFF94A3B8).copy(alpha = 0.18f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * percent.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            Text(
                text = "${(percent * 100).toInt()}%",
                style = MaterialTheme.typography.titleMedium,
                color = accent,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        if (!caption.isNullOrBlank()) {
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 网络上下行最近采样折线：按窗口内峰值归一化，避免低速时曲线贴底。 */
@Composable
internal fun NetworkTrendChart(
    samples: List<MonitorSample>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val grid = Color(0xFF94A3B8).copy(alpha = 0.28f)
        repeat(3) { index ->
            val y = height * (index + 1) / 4f
            drawLine(grid, Offset(0f, y), Offset(width, y), strokeWidth = 1.dp.toPx())
        }
        if (samples.size < 2) return@Canvas
        val peak = samples.maxOf { maxOf(it.rxBytesPerSec, it.txBytesPerSec) }.coerceAtLeast(1L).toFloat()
        val stepX = width / (samples.size - 1).toFloat()

        fun linePath(selector: (MonitorSample) -> Long): Path = Path().apply {
            samples.forEachIndexed { index, sample ->
                val x = index * stepX
                val y = height - (selector(sample) / peak).coerceIn(0f, 1f) * height
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(linePath { it.rxBytesPerSec }, RxColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        drawPath(linePath { it.txBytesPerSec }, TxColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** 折线图例：颜色点 + 标签。 */
@Composable
internal fun ChartLegend(vararg entries: Pair<String, Color>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        entries.forEach { (label, color) ->
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}
