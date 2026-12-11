package com.autoledger.feature.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.autoledger.feature.ui.theme.AppearanceConfig
import com.autoledger.feature.ui.theme.BackgroundStyle
import com.autoledger.feature.ui.theme.LocalAppearanceConfig
import com.autoledger.feature.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * 全屏 HyperOS 弥散光感 / 自定义壁纸背景层。
 * 配合 Android 12+ 硬件加速 RenderEffect 模糊，为前景毛玻璃卡片与悬浮底栏提供真实的色彩折射底图。
 */
@Composable
fun HyperOsBackdrop(
    appearance: AppearanceConfig = LocalAppearanceConfig.current,
    modifier: Modifier = Modifier,
) {
    val darkTheme = LocalIsDarkTheme.current
    val colors = MaterialTheme.colorScheme
    val supportsRenderEffectBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val blurRadius: Dp = if (appearance.glassEnabled && appearance.backgroundStyle != BackgroundStyle.SOLID) {
        appearance.backdropBlurDp.dp
    } else {
        0.dp
    }

    Box(modifier = modifier.fillMaxSize()) {
        val blurModifier = if (supportsRenderEffectBlur && blurRadius > 0.5.dp) {
            Modifier
                .fillMaxSize()
                .blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
        } else {
            Modifier.fillMaxSize()
        }

        when (appearance.backgroundStyle) {
            BackgroundStyle.SOLID -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.surface),
                )
            }

            BackgroundStyle.CUSTOM_IMAGE -> {
                // Android 8–11 不支持 RenderEffect 硬件模糊，改用后台轻量下采样盒式软模糊兜底
                val compatBlurDp = if (!supportsRenderEffectBlur && blurRadius > 0.5.dp) {
                    (appearance.backdropBlurDp / 2f).toInt().coerceIn(1, 24)
                } else {
                    0
                }
                val bitmap by rememberDownsampledBitmap(appearance.customImagePath, compatBlurDp)
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap!!,
                        contentDescription = "自定义背景",
                        contentScale = ContentScale.Crop,
                        modifier = blurModifier,
                    )
                    // 轻量自适应可读性遮罩，保证亮/暗壁纸上文字与卡片清晰
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                if (darkTheme) {
                                    Color.Black.copy(alpha = 0.34f)
                                } else {
                                    Color.White.copy(alpha = 0.22f)
                                },
                            ),
                    )
                } else {
                    MeshGradientCanvas(
                        style = BackgroundStyle.HYPER_DAWN,
                        darkTheme = darkTheme,
                        primary = colors.primary,
                        secondary = colors.secondary,
                        tertiary = colors.tertiary,
                        surface = colors.surface,
                        modifier = blurModifier,
                    )
                }
            }

            else -> {
                MeshGradientCanvas(
                    style = appearance.backgroundStyle,
                    darkTheme = darkTheme,
                    primary = colors.primary,
                    secondary = colors.secondary,
                    tertiary = colors.tertiary,
                    surface = colors.surface,
                    modifier = blurModifier,
                )
            }
        }
    }
}

@Composable
fun MeshGradientCanvas(
    style: BackgroundStyle,
    darkTheme: Boolean,
    primary: Color,
    secondary: Color,
    tertiary: Color,
    surface: Color,
    modifier: Modifier = Modifier,
) {
    val paletteColors = when (style) {
        BackgroundStyle.HYPER_DAWN -> if (darkTheme) {
            listOf(
                Color(0xFF0A1224),
                Color(0xFF153D7A),
                Color(0xFF56327C),
                Color(0xFF0D5C63),
                Color(0xFF6B2D5C),
            )
        } else {
            listOf(
                Color(0xFFF3F7FD),
                Color(0xFF8CC5FF),
                Color(0xFFCDB4FF),
                Color(0xFF9DE8D7),
                Color(0xFFFFC9B9),
            )
        }

        BackgroundStyle.AURORA_MESH -> if (darkTheme) {
            listOf(
                lerp(Color(0xFF080E16), primary, 0.14f),
                lerp(primary, Color(0xFF0A2444), 0.30f),
                lerp(tertiary, Color(0xFF1A163A), 0.28f),
                lerp(secondary, Color(0xFF0C2D2B), 0.35f),
                primary.copy(alpha = 0.65f),
            )
        } else {
            listOf(
                lerp(Color(0xFFF6F9FC), primary, 0.06f),
                lerp(primary, Color.White, 0.42f),
                lerp(tertiary, Color.White, 0.45f),
                lerp(secondary, Color.White, 0.48f),
                lerp(primary, Color(0xFFFFF2E6), 0.55f),
            )
        }

        BackgroundStyle.NEBULA_FLOW -> if (darkTheme) {
            listOf(
                Color(0xFF0B0A1A),
                Color(0xFF4B2E99),
                Color(0xFF174B8A),
                Color(0xFF8C2D67),
                Color(0xFF1B7A7A),
            )
        } else {
            listOf(
                Color(0xFFF5F3FF),
                Color(0xFFB59CFF),
                Color(0xFF8AC8FF),
                Color(0xFFFFB2D0),
                Color(0xFF9CEAEF),
            )
        }

        BackgroundStyle.GLACIER_MIST -> if (darkTheme) {
            listOf(
                Color(0xFF0A141A),
                Color(0xFF194A5E),
                Color(0xFF223B59),
                Color(0xFF1E564E),
                Color(0xFF314D63),
            )
        } else {
            listOf(
                Color(0xFFF1F8FA),
                Color(0xFF9EE1F2),
                Color(0xFFC2DCFA),
                Color(0xFFAEEBD8),
                Color(0xFFDCEEF8),
            )
        }

        else -> listOf(surface, primary, secondary, tertiary, surface)
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val baseAlpha = if (darkTheme) 0.58f else 0.52f

        // 底层大渐变
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    paletteColors[0],
                    lerp(paletteColors[0], paletteColors[1], if (darkTheme) 0.25f else 0.22f),
                    lerp(paletteColors[0], paletteColors[2], if (darkTheme) 0.22f else 0.18f),
                ),
                start = Offset.Zero,
                end = Offset(w, h),
            ),
        )

        // 左上主光球
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(paletteColors[1].copy(alpha = baseAlpha), Color.Transparent),
                center = Offset(w * 0.18f, h * 0.14f),
                radius = max(w, h) * 0.56f,
            ),
            radius = max(w, h) * 0.56f,
            center = Offset(w * 0.18f, h * 0.14f),
        )

        // 右上辅助光球
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(paletteColors[2].copy(alpha = baseAlpha * 0.92f), Color.Transparent),
                center = Offset(w * 0.88f, h * 0.24f),
                radius = max(w, h) * 0.52f,
            ),
            radius = max(w, h) * 0.52f,
            center = Offset(w * 0.88f, h * 0.24f),
        )

        // 中下流动光球
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(paletteColors[3].copy(alpha = baseAlpha * 0.85f), Color.Transparent),
                center = Offset(w * 0.25f, h * 0.72f),
                radius = max(w, h) * 0.54f,
            ),
            radius = max(w, h) * 0.54f,
            center = Offset(w * 0.25f, h * 0.72f),
        )

        // 右下点缀光球
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(paletteColors[4].copy(alpha = baseAlpha * 0.80f), Color.Transparent),
                center = Offset(w * 0.84f, h * 0.86f),
                radius = max(w, h) * 0.48f,
            ),
            radius = max(w, h) * 0.48f,
            center = Offset(w * 0.84f, h * 0.86f),
        )
    }
}

@Composable
private fun rememberDownsampledBitmap(
    path: String?,
    compatBlurRadius: Int = 0,
): androidx.compose.runtime.State<ImageBitmap?> {
    val context = LocalContext.current
    return produceState<ImageBitmap?>(initialValue = null, key1 = path, key2 = compatBlurRadius) {
        value = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val maxEdge = if (compatBlurRadius > 0) 360 else 1440
                    val rawBitmap: Bitmap? = if (path.startsWith(AppearanceConfig.ASSET_URI_PREFIX)) {
                        val assetName = path.removePrefix(AppearanceConfig.ASSET_URI_PREFIX)
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.assets.open(assetName).use { BitmapFactory.decodeStream(it, null, bounds) }
                        val maxDim = max(bounds.outWidth, bounds.outHeight)
                        var sample = 1
                        while (maxDim / sample > maxEdge) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        context.assets.open(assetName).use {
                            BitmapFactory.decodeStream(it, null, opts)
                        }
                    } else {
                        val file = File(path)
                        if (!file.exists()) return@runCatching null
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(path, bounds)
                        val maxDim = max(bounds.outWidth, bounds.outHeight)
                        var sample = 1
                        while (maxDim / sample > maxEdge) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeFile(path, opts)
                    }
                    val finalBitmap = if (rawBitmap != null && compatBlurRadius > 0) {
                        applyCompatBoxBlur(rawBitmap, radius = compatBlurRadius.coerceIn(1, 18))
                    } else {
                        rawBitmap
                    }
                    finalBitmap?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
}

/**
 * Android 8–11 兼容软模糊（双通道可分离均值盒式模糊，在下采样 360px 图像上耗时 < 10ms）。
 */
private fun applyCompatBoxBlur(source: Bitmap, radius: Int): Bitmap {
    val w = source.width
    val h = source.height
    if (w <= 2 || h <= 2 || radius <= 0) return source
    val srcPixels = IntArray(w * h)
    source.getPixels(srcPixels, 0, w, 0, 0, w, h)
    val tmpPixels = IntArray(w * h)
    val outPixels = IntArray(w * h)
    val div = radius * 2 + 1

    // 重复 2 遍盒式模糊以逼近高斯平滑
    var input = srcPixels
    var output = outPixels
    repeat(2) {
        // Horizontal pass
        for (y in 0 until h) {
            val rowOffset = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (k in -radius..radius) {
                val p = input[rowOffset + k.coerceIn(0, w - 1)]
                rSum += (p ushr 16) and 0xFF
                gSum += (p ushr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (x in 0 until w) {
                tmpPixels[rowOffset + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val addP = input[rowOffset + (x + radius + 1).coerceAtMost(w - 1)]
                val subP = input[rowOffset + (x - radius).coerceAtLeast(0)]
                rSum += ((addP ushr 16) and 0xFF) - ((subP ushr 16) and 0xFF)
                gSum += ((addP ushr 8) and 0xFF) - ((subP ushr 8) and 0xFF)
                bSum += (addP and 0xFF) - (subP and 0xFF)
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (k in -radius..radius) {
                val p = tmpPixels[k.coerceIn(0, h - 1) * w + x]
                rSum += (p ushr 16) and 0xFF
                gSum += (p ushr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (y in 0 until h) {
                output[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val addP = tmpPixels[(y + radius + 1).coerceAtMost(h - 1) * w + x]
                val subP = tmpPixels[(y - radius).coerceAtLeast(0) * w + x]
                rSum += ((addP ushr 16) and 0xFF) - ((subP ushr 16) and 0xFF)
                gSum += ((addP ushr 8) and 0xFF) - ((subP ushr 8) and 0xFF)
                bSum += (addP and 0xFF) - (subP and 0xFF)
            }
        }
        input = output
    }
    val blurred = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    blurred.setPixels(output, 0, w, 0, 0, w, h)
    return blurred
}

/**
 * 计算 HyperOS 毛玻璃卡片底色。
 */
@Composable
fun hyperGlassContainerColor(
    solidFallback: Color,
    elevated: Boolean = false,
    tintWithPrimary: Boolean = false,
): Color {
    val appearance = LocalAppearanceConfig.current
    if (!appearance.glassEnabled) return solidFallback

    val darkTheme = LocalIsDarkTheme.current
    val colors = MaterialTheme.colorScheme
    val baseOpacity = appearance.glassOpacity
    val effectiveAlpha = when {
        tintWithPrimary -> (baseOpacity * 0.82f).coerceIn(0.32f, 0.86f)
        elevated -> (baseOpacity + 0.08f).coerceAtMost(0.94f)
        else -> baseOpacity
    }

    val glassBase = when {
        tintWithPrimary -> lerp(colors.primaryContainer, if (darkTheme) Color(0xFF141B24) else Color.White, 0.20f)
        darkTheme -> lerp(Color(0xFF181E26), colors.surfaceContainerHigh, 0.35f)
        else -> lerp(Color.White, colors.surfaceContainerLowest, 0.35f)
    }

    return glassBase.copy(alpha = effectiveAlpha)
}

/**
 * HyperOS 标志性 3D 高光玻璃描边（左上高光、右下柔和衰减）。
 */
@Composable
fun hyperGlassRimBorder(
    strengthMultiplier: Float = 1f,
): BorderStroke? {
    val appearance = LocalAppearanceConfig.current
    if (!appearance.glassEnabled || appearance.glassBorderAlpha <= 0.01f) return null

    val darkTheme = LocalIsDarkTheme.current
    val k = (appearance.glassBorderAlpha * strengthMultiplier).coerceIn(0f, 1f)
    val topHighlight = if (darkTheme) Color.White.copy(alpha = 0.28f * k) else Color.White.copy(alpha = 0.82f * k)
    val midHighlight = if (darkTheme) Color.White.copy(alpha = 0.10f * k) else Color.White.copy(alpha = 0.36f * k)
    val bottomEdge = if (darkTheme) Color.White.copy(alpha = 0.04f * k) else Color.White.copy(alpha = 0.18f * k)

    return BorderStroke(
        width = 0.9.dp,
        brush = Brush.linearGradient(
            colors = listOf(topHighlight, midHighlight, bottomEdge),
        ),
    )
}

/**
 * HyperOS 玻璃表面微弱顶部光泽渐变，增加亚克力厚重质感。
 */
@Composable
fun Modifier.hyperGlassSheen(shape: Shape): Modifier {
    val appearance = LocalAppearanceConfig.current
    if (!appearance.glassEnabled) return this
    val darkTheme = LocalIsDarkTheme.current
    val sheenAlpha = if (darkTheme) 0.08f else 0.28f
    return this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = sheenAlpha * appearance.glassBorderAlpha.coerceAtLeast(0.35f)),
                    Color.Transparent,
                ),
            ),
        )
}

/**
 * 上下滑动视口边缘由小到大加载动效（纯 GPU graphicsLayer 读取，滚动期间零重组）：
 * - 向上回滑时，上方卡片从顶部边缘由小到大（0.86x → 1.0x）平滑展开；
 * - 向下浏览时，下方卡片从底部边缘同样由小到大柔和浮现；
 * - 位于屏幕主体区域及首项静止态保持 100% 原尺寸清晰可读。
 */
fun Modifier.scrollScaleCapsule(
    minTopScale: Float = 0.86f,
    minBottomScale: Float = 0.90f,
    minAlpha: Float = 0.62f,
    maxCardHeightDp: Dp = 240.dp,
): Modifier = composed {
    if (!LocalAppearanceConfig.current.capsuleMotionEnabled) return@composed this
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val topBufferPx = with(density) { 10.dp.toPx() }
    val bottomZonePx = with(density) { 150.dp.toPx() }
    val bottomInsetPx = with(density) { 72.dp.toPx() }
    val maxCardHeightPx = with(density) { maxCardHeightDp.toPx() }

    var itemTopY by remember { mutableFloatStateOf(Float.NaN) }
    var itemHeight by remember { mutableFloatStateOf(0f) }
    var rootHeight by remember { mutableFloatStateOf(0f) }

    this
        .onGloballyPositioned { coords ->
            itemTopY = coords.positionInWindow().y
            itemHeight = coords.size.height.toFloat()
            rootHeight = coords.findRootCoordinates().size.height.toFloat()
        }
        .graphicsLayer {
            val y = itemTopY
            val h = itemHeight
            val rh = rootHeight
            // 较大卡片（高度 > 240dp，如统计图表/设置表单/调色板）不应用滚动缩放，保持 100% 稳定可读
            if (y.isNaN() || h <= 0f || rh <= 0f || h > maxCardHeightPx) {
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
                return@graphicsLayer
            }

            // 顶部边缘由小到大区间：卡片上沿低于顶部静止线（statusBarTopPx + topBufferPx）时按露出比例缩放
            val topRestLine = statusBarTopPx + topBufferPx
            val topZone = h.coerceIn(120f, 360f)
            val topProgress = if (y >= topRestLine) {
                1f
            } else {
                ((y - (topRestLine - topZone)) / topZone).coerceIn(0f, 1f)
            }

            // 底部边缘由小到大区间：卡片从底栏上方进入视口时柔和放大
            val bottomEdge = rh - bottomInsetPx
            val bottomProgress = ((bottomEdge - y) / bottomZonePx).coerceIn(0f, 1f)

            val raw = minOf(topProgress, bottomProgress)
            if (raw >= 0.999f) {
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
                return@graphicsLayer
            }

            // Smoothstep 缓动，呈现澎湃 OS 丝滑弹性过渡
            val eased = raw * raw * (3f - 2f * raw)
            val targetMinScale = if (topProgress <= bottomProgress) minTopScale else minBottomScale
            val s = targetMinScale + (1f - targetMinScale) * eased
            scaleX = s
            scaleY = s
            alpha = minAlpha + (1f - minAlpha) * eased
            transformOrigin = if (topProgress <= bottomProgress) {
                TransformOrigin(0.5f, 0.9f)
            } else {
                TransformOrigin(0.5f, 0.1f)
            }
        }
}

/**
 * 全应用胶囊卡片入场 / 滚动加载动效（纯 GPU graphicsLayer，120Hz 滚动零卡顿）：
 * 轻微上浮 + 弹性缩放 + 柔和淡入，呈现 HyperOS 胶囊卡片质感。
 */
fun Modifier.capsuleCardEnterMotion(
    initialOffsetY: Float = 26f,
    initialScale: Float = 0.96f,
): Modifier = composed {
    if (!LocalAppearanceConfig.current.capsuleMotionEnabled) return@composed this
    val progress = remember { Animatable(0f) }
    val alphaAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch {
            alphaAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220),
            )
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
    }
    this.graphicsLayer {
        val p = progress.value
        alpha = alphaAnim.value
        translationY = initialOffsetY * (1f - p)
        val s = initialScale + (1f - initialScale) * p
        scaleX = s
        scaleY = s
    }
}

/**
 * 通用 HyperOS 毛玻璃容器（自动在关闭毛玻璃时退化为标准 M3 Surface，点击自带弹性按压缩放）。
 */
@Composable
fun HyperGlassSurface(
    shape: Shape,
    solidFallbackColor: Color,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    tintWithPrimary: Boolean = false,
    onClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val containerColor = hyperGlassContainerColor(
        solidFallback = solidFallbackColor,
        elevated = elevated,
        tintWithPrimary = tintWithPrimary,
    )
    val borderStroke = hyperGlassRimBorder(strengthMultiplier = if (tintWithPrimary) 1.15f else 1f)

    if (onClick != null) {
        val resolvedInteraction = interactionSource ?: remember { MutableInteractionSource() }
        val isPressed by resolvedInteraction.collectIsPressedAsState()
        val pressScale by animateFloatAsState(
            targetValue = if (isPressed) 0.975f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
            label = "capsulePressScale",
        )
        Surface(
            onClick = onClick,
            interactionSource = resolvedInteraction,
            modifier = modifier.graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = borderStroke,
        ) {
            Box(modifier = Modifier.hyperGlassSheen(shape), content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = borderStroke,
        ) {
            Box(modifier = Modifier.hyperGlassSheen(shape), content = content)
        }
    }
}

/**
 * 用于自定义毛玻璃色块/预览的小型装饰边框修饰符。
 */
fun Modifier.hyperGlassOutline(
    shape: Shape,
    darkTheme: Boolean,
    alpha: Float = 0.65f,
): Modifier = this.border(
    width = 0.9.dp,
    brush = Brush.linearGradient(
        colors = if (darkTheme) {
            listOf(Color.White.copy(alpha = 0.28f * alpha), Color.White.copy(alpha = 0.05f * alpha))
        } else {
            listOf(Color.White.copy(alpha = 0.85f * alpha), Color.White.copy(alpha = 0.20f * alpha))
        },
    ),
    shape = shape,
)
