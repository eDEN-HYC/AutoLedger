package com.autoledger.feature.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.feature.ui.theme.IncomeGreen
import com.autoledger.feature.ui.theme.PreAuthAmber
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class CategorySlice(
    val preset: CategoryPreset,
    val amountMinor: Long,
    val currencyCode: String,
)

data class DailySpendPoint(
    val dayOfMonth: Int,
    val amountMinor: Long,
)

private data class SliceArcGeometry(
    val slice: CategorySlice,
    val startAngle: Float,
    val sweepAngle: Float,
)

/**
 * Material 3 Expressive 可交互分类圆环图（全自适应浅色/深色与动态取色 + 弹性外扩动画）。
 */
@Composable
fun CategoryDonutChart(
    slices: List<CategorySlice>,
    totalMinor: Long,
    currencyCode: String,
    selectedCategoryId: String? = null,
    onSelectCategory: (String?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val positiveSlices = slices.filter { it.amountMinor > 0L }.sortedByDescending { it.amountMinor }
    val sum = positiveSlices.sumOf { it.amountMinor }.coerceAtLeast(1L)

    val geometries = buildList {
        var angle = -90f
        positiveSlices.forEach { slice ->
            val sweep = (slice.amountMinor.toFloat() / sum.toFloat()) * 360f
            add(SliceArcGeometry(slice = slice, startAngle = angle, sweepAngle = sweep))
            angle += sweep
        }
    }

    val selectedSlice = positiveSlices.firstOrNull { it.preset.id == selectedCategoryId }

    val chartScale by animateFloatAsState(
        targetValue = if (selectedSlice != null) 1.05f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "donut_scale",
    )

    val expansionById: Map<String, Float> = positiveSlices.associate { slice ->
        val progress by animateFloatAsState(
            targetValue = if (slice.preset.id == selectedCategoryId) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "slice_expand_${slice.preset.id}",
        )
        slice.preset.id to progress
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .size(208.dp)
                    .graphicsLayer {
                        scaleX = chartScale
                        scaleY = chartScale
                    }
                    .pointerInput(geometries, selectedCategoryId) {
                        detectTapGestures { tapOffset ->
                            if (geometries.isEmpty()) return@detectTapGestures
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = tapOffset.x - cx
                            val dy = tapOffset.y - cy
                            val dist = hypot(dx, dy)
                            val baseRadius = (minOf(size.width, size.height) / 2f) - 22.dp.toPx()
                            val innerHit = baseRadius - 28.dp.toPx()
                            val outerHit = baseRadius + 26.dp.toPx()

                            if (dist < innerHit) {
                                onSelectCategory(null)
                                return@detectTapGestures
                            }
                            if (dist > outerHit) return@detectTapGestures

                            val rawDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                            val normalizedDeg = ((rawDeg + 90f) % 360f + 360f) % 360f
                            val hit = geometries.firstOrNull { geo ->
                                val startFromTop = ((geo.startAngle + 90f) % 360f + 360f) % 360f
                                normalizedDeg >= startFromTop && normalizedDeg <= startFromTop + geo.sweepAngle
                            }
                            if (hit != null) {
                                val next = if (selectedCategoryId == hit.slice.preset.id) null else hit.slice.preset.id
                                onSelectCategory(next)
                            }
                        }
                    },
            ) {
                val baseStroke = 18.dp.toPx()
                val extraStroke = 8.dp.toPx()
                val popOutDistance = 9.dp.toPx()
                val margin = 20.dp.toPx()
                val diameter = minOf(size.width, size.height) - margin * 2f
                val baseTopLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                val arcSize = Size(diameter, diameter)

                drawArc(
                    color = colors.surfaceContainerHighest,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = baseTopLeft,
                    size = arcSize,
                    style = Stroke(width = baseStroke),
                )

                geometries.forEach { geo ->
                    val expand = expansionById[geo.slice.preset.id] ?: 0f
                    val gap = if (geometries.size > 1) 2.5f else 0f
                    val midAngleRad = ((geo.startAngle + geo.sweepAngle / 2f) * PI / 180.0)
                    val offsetX = (cos(midAngleRad) * popOutDistance * expand).toFloat()
                    val offsetY = (sin(midAngleRad) * popOutDistance * expand).toFloat()
                    val strokeW = baseStroke + extraStroke * expand
                    val alpha = when {
                        selectedCategoryId == null -> 1f
                        geo.slice.preset.id == selectedCategoryId -> 1f
                        else -> 0.28f
                    }

                    if (expand > 0.05f) {
                        drawArc(
                            color = geo.slice.preset.color.copy(alpha = 0.20f * expand),
                            startAngle = geo.startAngle + gap / 2f,
                            sweepAngle = (geo.sweepAngle - gap).coerceAtLeast(1f),
                            useCenter = false,
                            topLeft = Offset(baseTopLeft.x + offsetX, baseTopLeft.y + offsetY),
                            size = arcSize,
                            style = Stroke(width = strokeW + 9.dp.toPx() * expand, cap = StrokeCap.Butt),
                        )
                    }

                    drawArc(
                        color = geo.slice.preset.color.copy(alpha = alpha),
                        startAngle = geo.startAngle + gap / 2f,
                        sweepAngle = (geo.sweepAngle - gap).coerceAtLeast(1f),
                        useCenter = false,
                        topLeft = Offset(baseTopLeft.x + offsetX, baseTopLeft.y + offsetY),
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Butt),
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (selectedSlice != null) {
                    val pct = (selectedSlice.amountMinor * 100L) / sum
                    Text(
                        text = selectedSlice.preset.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = selectedSlice.preset.color,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "¥${CurrencyMinorUnit.toBigDecimal(selectedSlice.amountMinor, selectedSlice.currencyCode).toPlainString()}",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "占比 $pct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "本月支出",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "¥${CurrencyMinorUnit.toBigDecimal(totalMinor, currencyCode).toPlainString()}",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "点击扇区查看明细",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (positiveSlices.isEmpty()) {
            Text(
                text = "本月暂无已入账净支出数据。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                positiveSlices.forEach { slice ->
                    val pct = (slice.amountMinor * 100L) / sum
                    val ratio = (slice.amountMinor.toFloat() / sum.toFloat()).coerceIn(0.03f, 1f)
                    val isSelected = slice.preset.id == selectedCategoryId
                    val rowShape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(if (isSelected) colors.secondaryContainer else Color.Transparent)
                            .clickable {
                                onSelectCategory(if (isSelected) null else slice.preset.id)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${slice.preset.name} ($pct%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) colors.onSecondaryContainer else colors.onSurface,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                            Text(
                                text = "¥${CurrencyMinorUnit.toBigDecimal(slice.amountMinor, slice.currencyCode).toPlainString()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50)),
                            color = slice.preset.color,
                            trackColor = colors.surfaceContainerHighest,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Material 3 Expressive 每日消费柱状图。
 */
@Composable
fun DailySpendBarChart(
    points: List<DailySpendPoint>,
    currencyCode: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val maxVal = (points.maxOfOrNull { it.amountMinor } ?: 0L).coerceAtLeast(1L)
    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .padding(top = 8.dp, bottom = 6.dp),
        ) {
            if (points.isNotEmpty()) {
                val slotWidth = size.width / points.size.toFloat()
                val barWidth = (slotWidth * 0.56f).coerceIn(3.dp.toPx(), 10.dp.toPx())
                points.forEachIndexed { idx, pt ->
                    val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                    if (pt.amountMinor > 0L) {
                        val ratio = (pt.amountMinor.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f)
                        val h = size.height * ratio
                        val isPeak = pt.amountMinor == maxVal
                        drawRoundRect(
                            color = if (isPeak) colors.primary else colors.primary.copy(alpha = 0.45f),
                            topLeft = Offset(x, size.height - h),
                            size = Size(barWidth, h),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        )
                    } else {
                        drawRoundRect(
                            color = colors.surfaceContainerHighest,
                            topLeft = Offset(x, size.height - 3.dp.toPx()),
                            size = Size(barWidth, 3.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("01日", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(
                text = "峰值 ¥${CurrencyMinorUnit.toBigDecimal(maxVal, currencyCode).toPlainString()}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.primary,
            )
            Text("${points.size}日", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * 采集健康度环形评分表。
 */
@Composable
fun HealthScoreGauge(
    readyCount: Int,
    totalCount: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val ratio = if (totalCount > 0) (readyCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f
    val ringColor = when {
        readyCount >= totalCount -> colors.primary
        readyCount > 0 -> colors.tertiary
        else -> PreAuthAmber
    }
    val trackColor = ringColor.copy(alpha = 0.16f)
    Box(
        modifier = modifier.size(68.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(68.dp)) {
            val stroke = 5.5.dp.toPx()
            val inset = stroke / 2f
            val sz = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = sz,
                style = Stroke(stroke),
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * ratio,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = sz,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = "$readyCount/$totalCount",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    lineHeight = 18.sp,
                    fontFeatureSettings = "tnum",
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                color = ringColor,
            )
            Text(
                text = "就绪",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                color = colors.onSurfaceVariant,
            )
        }
    }
}
