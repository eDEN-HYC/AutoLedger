package com.autoledger.feature.ui.screen

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autoledger.feature.ui.components.CategoryBadgeIcon
import com.autoledger.feature.ui.components.CategoryCatalog
import com.autoledger.feature.ui.components.HyperGlassSurface
import com.autoledger.feature.ui.components.MeshGradientCanvas
import com.autoledger.feature.ui.components.TranStarHeroCard
import com.autoledger.feature.ui.components.TranStarPanelCard
import com.autoledger.feature.ui.components.TranStarSectionHeader
import com.autoledger.feature.ui.components.TranStarTag
import com.autoledger.feature.ui.components.hyperGlassOutline
import com.autoledger.feature.ui.theme.AppearanceConfig
import com.autoledger.feature.ui.theme.AppearanceRepository
import com.autoledger.feature.ui.theme.BackgroundStyle
import com.autoledger.feature.ui.theme.IconStyle
import com.autoledger.feature.ui.theme.LocalIsDarkTheme
import com.autoledger.feature.ui.theme.ThemeMode
import com.autoledger.feature.ui.theme.ThemePalette
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class PersonalizationViewModel @Inject constructor(
    private val appearanceRepository: AppearanceRepository,
) : ViewModel() {

    val config: StateFlow<AppearanceConfig> = appearanceRepository.config

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        appearanceRepository.update { it.copy(themeMode = mode) }
    }

    fun setPalette(palette: ThemePalette) {
        appearanceRepository.update { it.copy(palette = palette) }
    }

    fun setCustomHue(hue: Float) {
        appearanceRepository.update { it.copy(palette = ThemePalette.CUSTOM, customHue = hue) }
    }

    fun setCustomSaturation(sat: Float) {
        appearanceRepository.update { it.copy(palette = ThemePalette.CUSTOM, customSaturation = sat) }
    }

    fun setBackgroundStyle(style: BackgroundStyle) {
        appearanceRepository.update { it.copy(backgroundStyle = style) }
    }

    fun setIconStyle(style: IconStyle) {
        appearanceRepository.update { it.copy(iconStyle = style) }
    }

    fun setGlassEnabled(enabled: Boolean) {
        appearanceRepository.update { it.copy(glassEnabled = enabled) }
    }

    fun setGlassOpacity(opacity: Float) {
        appearanceRepository.update { it.copy(glassOpacity = opacity) }
    }

    fun setBackdropBlurDp(blurDp: Float) {
        appearanceRepository.update { it.copy(backdropBlurDp = blurDp) }
    }

    fun setGlassBorderAlpha(alpha: Float) {
        appearanceRepository.update { it.copy(glassBorderAlpha = alpha) }
    }

    fun setFloatingGlassNavBar(enabled: Boolean) {
        appearanceRepository.update { it.copy(floatingGlassNavBar = enabled) }
    }

    fun setCapsuleMotionEnabled(enabled: Boolean) {
        appearanceRepository.update { it.copy(capsuleMotionEnabled = enabled) }
    }

    fun importBackgroundImage(uri: Uri) {
        viewModelScope.launch {
            val result = appearanceRepository.importCustomBackgroundImage(uri)
            _feedbackMessage.value = result.fold(
                onSuccess = { "已应用自定义背景图并开启毛玻璃效果" },
                onFailure = { "背景图导入失败：${it.message}" },
            )
        }
    }

    fun clearBackgroundImage() {
        appearanceRepository.clearCustomBackgroundImage()
        _feedbackMessage.value = "已清除自定义背景图"
    }

    fun resetDefaults() {
        appearanceRepository.resetToHyperOsDefault()
        _feedbackMessage.value = "已恢复默认亚克力毛玻璃外观"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalizationScreen(
    viewModel: PersonalizationViewModel = hiltViewModel(),
) {
    val config by viewModel.config.collectAsState()
    val feedback by viewModel.feedbackMessage.collectAsState()
    val colors = MaterialTheme.colorScheme
    val darkTheme = LocalIsDarkTheme.current

    val imagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBackgroundImage(uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. 顶部标题栏
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "个性化",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "界面配色、背景光感与亚克力毛玻璃",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                TextButton(onClick = viewModel::resetDefaults) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重置")
                }
            }
        }

        // 2. 实时 HyperOS 毛玻璃效果预览卡
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TranStarHeroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "实时质感预览",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onPrimaryContainer.copy(alpha = 0.85f),
                            fontWeight = FontWeight.SemiBold,
                        )
                        TranStarTag(
                            text = if (config.glassEnabled) "亚克力毛玻璃" else "标准纯色",
                            color = colors.primary,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "¥3,280.50",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.onPrimaryContainer,
                    )
                    Spacer(Modifier.height(10.dp))
                    HyperGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        solidFallbackColor = colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CategoryBadgeIcon(preset = CategoryCatalog.byId("food"))
                                Column {
                                    Text(
                                        text = "星巴克咖啡 · 支付宝",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurface,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "通透 ${(config.glassOpacity * 100).roundToInt()}% · 模糊 ${config.backdropBlurDp.roundToInt()}dp",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = "-¥32.00",
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurface,
                            )
                        }
                    }
                }
            }
        }

        feedback?.let { msg ->
            item {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        // 3. 外观模式（跟随系统 / 浅色 / 深色）
        item {
            TranStarSectionHeader(title = "深浅外观模式")
            Spacer(Modifier.height(8.dp))
            TranStarPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = config.themeMode == mode
                        Surface(
                            onClick = { viewModel.setThemeMode(mode) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50),
                            color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh.copy(alpha = 0.55f),
                            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. 界面主题颜色（预设色板 + 自定义色相）
        item {
            TranStarSectionHeader(
                title = "界面主题颜色",
                trailing = config.palette.label,
            )
            Spacer(Modifier.height(8.dp))
            TranStarPanelCard {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ThemePalette.entries.forEach { palette ->
                        val selected = config.palette == palette
                        val swatchColor = when (palette) {
                            ThemePalette.CUSTOM -> Color.hsl(config.customHue, config.customSaturation, 0.52f)
                            else -> Color(palette.previewHex)
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { viewModel.setPalette(palette) }
                                .padding(vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (palette == ThemePalette.DYNAMIC) {
                                            Modifier.background(
                                                Brush.sweepGradient(
                                                    listOf(
                                                        Color(0xFF34D399),
                                                        Color(0xFF38BDF8),
                                                        Color(0xFFA78BFA),
                                                        Color(0xFFF472B6),
                                                        Color(0xFF34D399),
                                                    )
                                                )
                                            )
                                        } else {
                                            Modifier.background(swatchColor)
                                        }
                                    )
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.5.dp, colors.onSurface, CircleShape)
                                        } else {
                                            Modifier.border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                                        }
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "已选中",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                } else if (palette == ThemePalette.CUSTOM) {
                                    Icon(
                                        Icons.Default.Palette,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.9f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else if (palette == ThemePalette.DYNAMIC) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = palette.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colors.primary else colors.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = config.palette == ThemePalette.DYNAMIC && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    Text(
                        text = "当前设备低于 Android 12，不支持系统壁纸动态取色，已自动使用「薄荷青绿」配色。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }

                AnimatedVisibility(visible = config.palette == ThemePalette.CUSTOM) {
                    Column(modifier = Modifier.padding(top = 14.dp)) {
                        Text(
                            text = "自定义色相（${config.customHue.roundToInt()}°）",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        // 彩虹色相预览条
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(50)),
                        ) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.hsl(0f, config.customSaturation, 0.52f),
                                        Color.hsl(60f, config.customSaturation, 0.52f),
                                        Color.hsl(120f, config.customSaturation, 0.52f),
                                        Color.hsl(180f, config.customSaturation, 0.52f),
                                        Color.hsl(240f, config.customSaturation, 0.52f),
                                        Color.hsl(300f, config.customSaturation, 0.52f),
                                        Color.hsl(360f, config.customSaturation, 0.52f),
                                    )
                                )
                            )
                        }
                        Slider(
                            value = config.customHue,
                            onValueChange = viewModel::setCustomHue,
                            valueRange = 0f..360f,
                        )
                        Text(
                            text = "色彩饱和度（${(config.customSaturation * 100).roundToInt()}%）",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                        )
                        Slider(
                            value = config.customSaturation,
                            onValueChange = viewModel::setCustomSaturation,
                            valueRange = 0.20f..0.95f,
                        )
                    }
                }
            }
        }

        // 5. 界面背景风格与自定义壁纸
        item {
            TranStarSectionHeader(
                title = "界面背景",
                trailing = config.backgroundStyle.label,
            )
            Spacer(Modifier.height(8.dp))
            TranStarPanelCard {
                val styles = BackgroundStyle.entries
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    styles.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { style ->
                                val selected = config.backgroundStyle == style
                                val cardShape = RoundedCornerShape(18.dp)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(86.dp)
                                        .clip(cardShape)
                                        .then(
                                            if (selected) {
                                                Modifier.border(2.dp, colors.primary, cardShape)
                                            } else {
                                                Modifier.hyperGlassOutline(cardShape, darkTheme, 0.55f)
                                            }
                                        )
                                        .clickable {
                                            if (style == BackgroundStyle.CUSTOM_IMAGE && config.customImagePath == null) {
                                                imagePickerLauncher.launch(arrayOf("image/*"))
                                            } else {
                                                viewModel.setBackgroundStyle(style)
                                            }
                                        },
                                ) {
                                    when (style) {
                                        BackgroundStyle.SOLID -> {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(colors.surfaceContainerHighest),
                                            )
                                        }
                                        BackgroundStyle.CUSTOM_IMAGE -> {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.linearGradient(
                                                            listOf(
                                                                colors.primaryContainer,
                                                                colors.tertiaryContainer,
                                                            )
                                                        )
                                                    ),
                                                contentAlignment = Alignment.TopEnd,
                                            ) {
                                                Icon(
                                                    Icons.Default.Image,
                                                    contentDescription = null,
                                                    tint = colors.onPrimaryContainer.copy(alpha = 0.45f),
                                                    modifier = Modifier
                                                        .padding(10.dp)
                                                        .size(22.dp),
                                                )
                                            }
                                        }
                                        else -> {
                                            MeshGradientCanvas(
                                                style = style,
                                                darkTheme = darkTheme,
                                                primary = colors.primary,
                                                secondary = colors.secondary,
                                                tertiary = colors.tertiary,
                                                surface = colors.surface,
                                            )
                                        }
                                    }

                                    // 底部半透明文字条
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .background(
                                                if (darkTheme) Color.Black.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.65f)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = style.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.onSurface,
                                                    maxLines = 1,
                                                )
                                                Text(
                                                    text = if (style == BackgroundStyle.CUSTOM_IMAGE && config.customImagePath != null) {
                                                        "已加载壁纸"
                                                    } else {
                                                        style.subtitle
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (selected) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = "已选中",
                                                    tint = colors.primary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { imagePickerLauncher.launch(arrayOf("image/*")) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (config.customImagePath != null) "更换背景图片" else "相册选择背景图")
                        }
                        if (config.customImagePath != null) {
                            OutlinedButton(onClick = viewModel::clearBackgroundImage) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("清除")
                            }
                        }
                    }
                }
            }
        }

        // 5.5 图标风格选择（澎湃玻璃 / 柔和拟态 / 极简线条）
        item {
            TranStarSectionHeader(
                title = "图标风格",
                trailing = config.iconStyle.label,
            )
            Spacer(Modifier.height(8.dp))
            TranStarPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val samplePresets = listOf(
                        CategoryCatalog.byId("food"),
                        CategoryCatalog.byId("digital"),
                        CategoryCatalog.byId("shopping"),
                    )
                    IconStyle.entries.forEachIndexed { idx, style ->
                        val selected = config.iconStyle == style
                        val cardShape = RoundedCornerShape(18.dp)
                        Surface(
                            onClick = { viewModel.setIconStyle(style) },
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (selected) {
                                        Modifier.border(2.dp, colors.primary, cardShape)
                                    } else {
                                        Modifier.hyperGlassOutline(cardShape, darkTheme, 0.5f)
                                    }
                                ),
                            shape = cardShape,
                            color = if (selected) {
                                colors.primaryContainer.copy(alpha = 0.52f)
                            } else {
                                colors.surfaceContainerHigh.copy(alpha = 0.42f)
                            },
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CategoryBadgeIcon(
                                    preset = samplePresets[idx % samplePresets.size],
                                    styleOverride = style,
                                )
                                Text(
                                    text = style.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) colors.primary else colors.onSurface,
                                    maxLines = 1,
                                )
                                Text(
                                    text = style.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. HyperOS 毛玻璃质感参数精调
        item {
            TranStarSectionHeader(
                title = "亚克力毛玻璃效果",
                trailing = if (config.glassEnabled) "已开启" else "已关闭",
            )
            Spacer(Modifier.height(8.dp))
            TranStarPanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "启用亚克力毛玻璃",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "全局卡片、列表与底栏叠加高光描边与背景折射",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = config.glassEnabled,
                            onCheckedChange = viewModel::setGlassEnabled,
                        )
                    }

                    AnimatedVisibility(visible = config.glassEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            GlassSliderRow(
                                label = "卡片不透明度（越小越通透）",
                                valueText = "${(config.glassOpacity * 100).roundToInt()}%",
                                value = config.glassOpacity,
                                valueRange = 0.30f..0.94f,
                                onValueChange = viewModel::setGlassOpacity,
                            )
                            GlassSliderRow(
                                label = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    "背景弥散模糊度"
                                } else {
                                    "背景弥散模糊度（Android 8–11 兼容模糊）"
                                },
                                valueText = "${config.backdropBlurDp.roundToInt()} dp",
                                value = config.backdropBlurDp,
                                valueRange = 0f..48f,
                                onValueChange = viewModel::setBackdropBlurDp,
                            )
                            GlassSliderRow(
                                label = "玻璃高光描边强度",
                                valueText = "${(config.glassBorderAlpha * 100).roundToInt()}%",
                                value = config.glassBorderAlpha,
                                valueRange = 0f..1f,
                                onValueChange = viewModel::setGlassBorderAlpha,
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "悬浮胶囊毛玻璃底栏",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurface,
                                    )
                                    Text(
                                        text = "圆角悬浮式导航栏，带玻璃高光描边",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = config.floatingGlassNavBar,
                                    onCheckedChange = viewModel::setFloatingGlassNavBar,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "胶囊卡片滑动缩放动效",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "上下滑动时顶部与底部卡片由小到大弹性展开",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = config.capsuleMotionEnabled,
                            onCheckedChange = viewModel::setCapsuleMotionEnabled,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
    }
}
