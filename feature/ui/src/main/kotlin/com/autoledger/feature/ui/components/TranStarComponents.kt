package com.autoledger.feature.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DirectionsTransit
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.engine.MerchantCategoryClassifier
import com.autoledger.feature.ui.theme.ExpenseRed
import com.autoledger.feature.ui.theme.IconStyle
import com.autoledger.feature.ui.theme.IncomeGreen
import com.autoledger.feature.ui.theme.LocalAppearanceConfig
import com.autoledger.feature.ui.theme.LocalIsDarkTheme
import com.autoledger.feature.ui.theme.PreAuthAmber
import com.autoledger.feature.ui.theme.RefundTeal

/**
 * Android 16 / Material 3 Expressive 分段列表圆角与间距规范（参考 TelemetryCleaner SegmentedList）。
 */
object SegmentedListDefaults {
    val Gap: Dp = 2.dp
    val OuterCorner: Dp = 20.dp
    val InnerCorner: Dp = 4.dp
    val PressedCorner: Dp = 14.dp
}

/**
 * 分段列表单行按压弹性圆角动画：首尾 20dp、中间 4dp，按压瞬间弹性变形为 14dp。
 */
@Composable
fun rememberAnimatedSegmentedShape(
    index: Int,
    count: Int,
    interactionSource: InteractionSource? = null,
    outerCorner: Dp = SegmentedListDefaults.OuterCorner,
    innerCorner: Dp = SegmentedListDefaults.InnerCorner,
): Shape {
    val pressed = interactionSource?.collectIsPressedAsState()?.value == true
    val spec = spring<Dp>(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy)
    val topTarget = when {
        pressed -> SegmentedListDefaults.PressedCorner
        count <= 1 || index == 0 -> outerCorner
        else -> innerCorner
    }
    val bottomTarget = when {
        pressed -> SegmentedListDefaults.PressedCorner
        count <= 1 || index == count - 1 -> outerCorner
        else -> innerCorner
    }
    val top by animateDpAsState(targetValue = topTarget, animationSpec = spec, label = "segTop")
    val bottom by animateDpAsState(targetValue = bottomTarget, animationSpec = spec, label = "segBottom")
    return RoundedCornerShape(
        topStart = top,
        topEnd = top,
        bottomStart = bottom,
        bottomEnd = bottom,
    )
}

/**
 * Material 3 Expressive / HyperOS 毛玻璃面板卡片（24dp 大圆角，自动适配毛玻璃高光描边与通透度）。
 */
@Composable
fun TranStarPanelCard(
    modifier: Modifier = Modifier,
    accentColor: Color = Color.Unspecified,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val fallbackBg = if (highlighted) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    HyperGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .scrollScaleCapsule()
            .capsuleCardEnterMotion(),
        shape = shape,
        solidFallbackColor = fallbackBg,
        contentColor = MaterialTheme.colorScheme.onSurface,
        elevated = highlighted,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            content = content,
        )
    }
}

/**
 * Material 3 Expressive / HyperOS 毛玻璃标志性主状态大圆角胶囊卡（28dp 圆角 + primaryContainer 通透色调）。
 */
@Composable
fun TranStarHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    HyperGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .scrollScaleCapsule(minTopScale = 0.88f)
            .capsuleCardEnterMotion(initialOffsetY = 20f, initialScale = 0.97f),
        shape = shape,
        solidFallbackColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        tintWithPrimary = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            content = content,
        )
    }
}

/**
 * Material 3 Expressive 大气分组标题（清晰大字号 + 右侧简洁辅助摘要）。
 */
@Composable
fun TranStarSectionHeader(
    title: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

/**
 * 胶囊状态标签（RoundedCornerShape(50)，参考 TelemetryCleaner StatusBadge）。
 */
@Composable
fun TranStarTag(
    text: String,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val resolvedColor = if (color == Color.Unspecified) MaterialTheme.colorScheme.primary else color
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = resolvedColor.copy(alpha = 0.14f),
        contentColor = resolvedColor,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 预置分类视觉系统。
 */
data class CategoryPreset(
    val id: String,
    val name: String,
    val icon: ImageVector,
    val outlinedIcon: ImageVector,
    val color: Color,
)

object CategoryCatalog {
    val presets: List<CategoryPreset> = listOf(
        CategoryPreset("food", "餐饮美食", Icons.Rounded.Restaurant, Icons.Outlined.Restaurant, Color(0xFF1E8E66)),
        CategoryPreset("ai", "AI", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, Color(0xFF0EA5E9)),
        CategoryPreset("digital", "数码订阅", Icons.Rounded.Cloud, Icons.Outlined.Cloud, Color(0xFF2563EB)),
        CategoryPreset("shopping", "日用购物", Icons.Rounded.ShoppingBag, Icons.Outlined.ShoppingBag, Color(0xFF0E8A7D)),
        CategoryPreset("life", "生活服务", Icons.Rounded.LocalLaundryService, Icons.Outlined.LocalLaundryService, Color(0xFF06B6D4)),
        CategoryPreset("transport", "交通出行", Icons.Rounded.DirectionsTransit, Icons.Outlined.DirectionsTransit, Color(0xFF4F46E5)),
        CategoryPreset("entertainment", "娱乐游戏", Icons.Rounded.SportsEsports, Icons.Outlined.SportsEsports, Color(0xFF7C3AED)),
        CategoryPreset("travel", "旅行住宿", Icons.Rounded.Flight, Icons.Outlined.Flight, PreAuthAmber),
        CategoryPreset("housing", "居住水电", Icons.Rounded.Home, Icons.Outlined.Home, Color(0xFF059669)),
        CategoryPreset("health", "医疗健康", Icons.Rounded.LocalHospital, Icons.Outlined.LocalHospital, ExpenseRed),
        CategoryPreset("refund", "退款冲减", Icons.Rounded.Replay, Icons.Outlined.Replay, RefundTeal),
        CategoryPreset("transfer", "内部转账", Icons.Rounded.SwapHoriz, Icons.Outlined.SwapHoriz, Color(0xFF64748B)),
        CategoryPreset("income", "收入入账", Icons.Rounded.Savings, Icons.Outlined.Savings, IncomeGreen),
        CategoryPreset("other", "其他消费", Icons.Rounded.MoreHoriz, Icons.Outlined.MoreHoriz, Color(0xFF6B7280)),
    )

    fun normalizeId(id: String?): String? = when (id) {
        "ai_api" -> "ai"
        else -> id
    }

    fun resolveFor(tx: Transaction): CategoryPreset {
        val normalizedExplicit = normalizeId(tx.categoryId)
        if (normalizedExplicit != null && normalizedExplicit != "other") {
            presets.firstOrNull { it.id == normalizedExplicit }?.let { return it }
        }
        val classified = MerchantCategoryClassifier.classify(
            txType = tx.txType,
            merchantName = tx.merchantName,
            itemDescription = tx.itemDescription,
            note = tx.note,
        ).categoryId
        if (classified != null) {
            return byId(classified)
        }
        return byId(normalizedExplicit)
    }

    fun byId(id: String?): CategoryPreset {
        val normalized = normalizeId(id)
        return presets.firstOrNull { it.id == normalized } ?: presets.last()
    }
}

/**
 * 自适应图标风格的分类徽章（支持澎湃玻璃 / 柔和拟态 / 极简线条）。
 */
@Composable
fun CategoryBadgeIcon(
    preset: CategoryPreset,
    modifier: Modifier = Modifier,
    styleOverride: IconStyle? = null,
) {
    val style = styleOverride ?: LocalAppearanceConfig.current.iconStyle
    val darkTheme = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(14.dp)

    when (style) {
        IconStyle.HYPER_GLASS -> {
            val topColor = lerp(preset.color, Color.White, if (darkTheme) 0.16f else 0.30f)
            val bottomColor = lerp(preset.color, Color.Black, if (darkTheme) 0.25f else 0.08f)
            Box(
                modifier = modifier
                    .size(42.dp)
                    .clip(shape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                topColor.copy(alpha = if (darkTheme) 0.88f else 0.92f),
                                bottomColor.copy(alpha = if (darkTheme) 0.72f else 0.80f),
                            )
                        )
                    )
                    .border(
                        width = 0.9.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (darkTheme) 0.45f else 0.85f),
                                Color.White.copy(alpha = 0.10f),
                            )
                        ),
                        shape = shape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = preset.icon,
                    contentDescription = preset.name,
                    tint = Color.White,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        IconStyle.SOFT_TONAL -> {
            Box(
                modifier = modifier
                    .size(42.dp)
                    .clip(shape)
                    .background(preset.color.copy(alpha = if (darkTheme) 0.22f else 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = preset.icon,
                    contentDescription = preset.name,
                    tint = if (darkTheme) lerp(preset.color, Color.White, 0.25f) else preset.color,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        IconStyle.MINIMAL_OUTLINE -> {
            val tint = if (darkTheme) lerp(preset.color, Color.White, 0.22f) else preset.color
            Box(
                modifier = modifier
                    .size(42.dp)
                    .clip(shape)
                    .background(tint.copy(alpha = 0.06f))
                    .border(1.2.dp, tint.copy(alpha = 0.55f), shape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = preset.outlinedIcon,
                    contentDescription = preset.name,
                    tint = tint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * 账户标识、采集通道与交易状态统一中文展示映射。
 */
object DisplayLabels {

    fun account(raw: String?): String {
        val id = raw?.trim().orEmpty()
        if (id.isEmpty()) return "未归类账户"
        if (id.contains("→")) {
            return id.split("→").joinToString(" → ") { part -> account(part) }
        }
        return when (id.uppercase()) {
            "WECHAT_BALANCE" -> "微信零钱"
            "WECHAT_LQT" -> "微信零钱通"
            "ALIPAY" -> "支付宝"
            "ALIPAY_BALANCE" -> "支付宝余额"
            "ALIPAY_HUABEI" -> "支付宝花呗"
            "ALIPAY_YEB" -> "支付宝余额宝"
            "ALIPAY_FAMILY_CARD" -> "支付宝亲情卡"
            "MANUAL" -> "手动记账"
            else -> {
                val cardMatch = Regex("^CARD_(\\d{4})$", RegexOption.IGNORE_CASE).matchEntire(id)
                if (cardMatch != null) {
                    "银行卡 (${cardMatch.groupValues[1]})"
                } else {
                    id
                }
            }
        }
    }

    fun channel(channel: CaptureChannel): String = when (channel) {
        CaptureChannel.NOTIFICATION -> "通知识别"
        CaptureChannel.ACCESSIBILITY -> "页面识别"
        CaptureChannel.SMS -> "银行短信"
        CaptureChannel.IMAP_EMAIL -> "邮箱对账"
        CaptureChannel.CSV_IMPORT -> "账单导入"
        CaptureChannel.PDF_IMPORT -> "PDF 导入"
        CaptureChannel.OCR_SCREENSHOT -> "截图识别"
        CaptureChannel.MANUAL -> "手动记账"
    }

    fun txType(type: TransactionType): String = when (type) {
        TransactionType.EXPENSE -> "支出"
        TransactionType.INCOME -> "收入"
        TransactionType.REFUND -> "退款"
        TransactionType.TRANSFER -> "内部转账"
    }

    fun status(status: TransactionStatus): String = when (status) {
        TransactionStatus.PENDING_AUTH -> "预授权"
        TransactionStatus.SETTLED -> "已入账"
        TransactionStatus.VOIDED -> "已撤销"
    }
}
