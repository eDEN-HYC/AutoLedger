package com.autoledger.feature.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * AutoLedger 主题与 HyperOS 毛玻璃视觉令牌：
 * - 支持跟随系统 / 浅色 / 深色模式
 * - 支持系统壁纸动态取色（Material You）、多套精选色板及自定义色相生成
 * - 通过 LocalAppearanceConfig 与 LocalIsDarkTheme 向全应用提供 HyperOS 亚克力毛玻璃参数
 */
val LocalAppearanceConfig = staticCompositionLocalOf { AppearanceConfig() }
val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val LightPrimary = Color(0xFF1E6551)
private val LightOnPrimary = Color(0xFFFFFFFF)
private val LightPrimaryContainer = Color(0xFFADF0D6)
private val LightOnPrimaryContainer = Color(0xFF002116)
private val LightSecondaryContainer = Color(0xFFD8E8DD)
private val LightOnSecondaryContainer = Color(0xFF15261F)
private val LightTertiaryContainer = Color(0xFFD6E4FF)
private val LightOnTertiaryContainer = Color(0xFF152D4A)
private val LightSurface = Color(0xFFF7FBF7)
private val LightSurfaceContainerLow = Color(0xFFF0F6F1)
private val LightSurfaceContainer = Color(0xFFEAF0EB)
private val LightSurfaceContainerHigh = Color(0xFFE4EAE5)
private val LightOnSurface = Color(0xFF191F1B)
private val LightOnSurfaceVariant = Color(0xFF414A44)

private val DarkPrimary = Color(0xFF91D3BA)
private val DarkOnPrimary = Color(0xFF003829)
private val DarkPrimaryContainer = Color(0xFF00513E)
private val DarkOnPrimaryContainer = Color(0xFFADF0D6)
private val DarkSecondaryContainer = Color(0xFF334A3F)
private val DarkOnSecondaryContainer = Color(0xFFCFE9D9)
private val DarkTertiaryContainer = Color(0xFF2B425E)
private val DarkOnTertiaryContainer = Color(0xFFD3E4FF)
private val DarkSurface = Color(0xFF111713)
private val DarkSurfaceContainerLow = Color(0xFF191F1B)
private val DarkSurfaceContainer = Color(0xFF1D241F)
private val DarkSurfaceContainerHigh = Color(0xFF272E29)
private val DarkOnSurface = Color(0xFFE0E6E1)
private val DarkOnSurfaceVariant = Color(0xFFBFC9C2)

// 语义色（兼容浅色与深色模式）
val ExpenseRed = Color(0xFFD93848)
val IncomeGreen = Color(0xFF1E8E66)
val RefundTeal = Color(0xFF0E8A7D)
val PreAuthAmber = Color(0xFFD97706)

// 兼容导出别名（逐步由 MaterialTheme.colorScheme 取代）
val TranStarBlack = DarkSurface
val TranStarSurface = DarkSurfaceContainerLow
val TranStarPanel = DarkSurfaceContainer
val TranStarPanelElevated = DarkSurfaceContainerHigh
val TranStarBorder = Color(0xFF36403A)
val TranStarGold = LightPrimary
val TranStarGoldBright = DarkPrimary
val TranStarGoldDim = Color(0xFF144B3C)
val TranStarCyan = RefundTeal
val TranStarCyanDim = Color(0xFF0B5C54)
val TranStarIvory = DarkOnSurface
val TranStarMuted = LightOnSurfaceVariant

private val ExpressiveLightColors = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = Color(0xFF4B6359),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = Color(0xFF3F6286),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightSurface,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceVariant = LightSurfaceContainer,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFFDDE4DF),
    outline = Color(0xFF717973),
    outlineVariant = Color(0xFFC1C9C2),
    error = ExpenseRed,
    onError = Color.White,
)

private val ExpressiveDarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = Color(0xFFB3CCC0),
    onSecondary = Color(0xFF1E352C),
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = Color(0xFFA7CBEF),
    onTertiary = Color(0xFF0A3354),
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkSurface,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceVariant = DarkSurfaceContainer,
    surfaceContainerLowest = Color(0xFF0C120E),
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFF313934),
    outline = Color(0xFF8A938C),
    outlineVariant = Color(0xFF404943),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

/**
 * 根据给定色相与饱和度生成和谐的 Material 3 Expressive 浅色/深色配色表。
 */
fun buildSeededColorScheme(
    hue: Float,
    saturation: Float,
    darkTheme: Boolean,
): ColorScheme {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0.08f, 0.95f)
    val secH = (h + 18f) % 360f
    val terH = (h + 48f) % 360f
    val neutralS = (s * 0.16f).coerceIn(0.03f, 0.14f)

    return if (!darkTheme) {
        lightColorScheme(
            primary = Color.hsl(h, s.coerceAtMost(0.82f), 0.40f),
            onPrimary = Color.White,
            primaryContainer = Color.hsl(h, (s * 0.85f).coerceIn(0.18f, 0.85f), 0.88f),
            onPrimaryContainer = Color.hsl(h, s.coerceAtMost(0.90f), 0.14f),
            secondary = Color.hsl(secH, (s * 0.42f).coerceIn(0.08f, 0.45f), 0.38f),
            onSecondary = Color.White,
            secondaryContainer = Color.hsl(secH, (s * 0.45f).coerceIn(0.10f, 0.48f), 0.89f),
            onSecondaryContainer = Color.hsl(secH, (s * 0.50f).coerceIn(0.12f, 0.50f), 0.16f),
            tertiary = Color.hsl(terH, (s * 0.55f).coerceIn(0.14f, 0.60f), 0.40f),
            onTertiary = Color.White,
            tertiaryContainer = Color.hsl(terH, (s * 0.62f).coerceIn(0.16f, 0.68f), 0.90f),
            onTertiaryContainer = Color.hsl(terH, (s * 0.60f).coerceIn(0.16f, 0.65f), 0.16f),
            background = Color.hsl(h, neutralS, 0.97f),
            onBackground = Color.hsl(h, neutralS, 0.11f),
            surface = Color.hsl(h, neutralS, 0.97f),
            onSurface = Color.hsl(h, neutralS, 0.11f),
            onSurfaceVariant = Color.hsl(h, neutralS, 0.30f),
            surfaceVariant = Color.hsl(h, neutralS * 1.1f, 0.91f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color.hsl(h, neutralS, 0.95f),
            surfaceContainer = Color.hsl(h, neutralS * 1.1f, 0.92f),
            surfaceContainerHigh = Color.hsl(h, neutralS * 1.15f, 0.89f),
            surfaceContainerHighest = Color.hsl(h, neutralS * 1.2f, 0.86f),
            outline = Color.hsl(h, neutralS, 0.47f),
            outlineVariant = Color.hsl(h, neutralS, 0.78f),
            error = ExpenseRed,
            onError = Color.White,
        )
    } else {
        darkColorScheme(
            primary = Color.hsl(h, (s * 0.82f).coerceIn(0.18f, 0.88f), 0.74f),
            onPrimary = Color.hsl(h, s.coerceAtMost(0.85f), 0.14f),
            primaryContainer = Color.hsl(h, (s * 0.75f).coerceIn(0.18f, 0.80f), 0.25f),
            onPrimaryContainer = Color.hsl(h, (s * 0.88f).coerceIn(0.20f, 0.90f), 0.90f),
            secondary = Color.hsl(secH, (s * 0.45f).coerceIn(0.10f, 0.48f), 0.76f),
            onSecondary = Color.hsl(secH, (s * 0.45f).coerceIn(0.10f, 0.48f), 0.18f),
            secondaryContainer = Color.hsl(secH, (s * 0.42f).coerceIn(0.10f, 0.46f), 0.26f),
            onSecondaryContainer = Color.hsl(secH, (s * 0.48f).coerceIn(0.12f, 0.52f), 0.88f),
            tertiary = Color.hsl(terH, (s * 0.60f).coerceIn(0.16f, 0.68f), 0.77f),
            onTertiary = Color.hsl(terH, (s * 0.60f).coerceIn(0.16f, 0.65f), 0.16f),
            tertiaryContainer = Color.hsl(terH, (s * 0.55f).coerceIn(0.15f, 0.62f), 0.27f),
            onTertiaryContainer = Color.hsl(terH, (s * 0.65f).coerceIn(0.18f, 0.72f), 0.90f),
            background = Color.hsl(h, neutralS * 1.2f, 0.08f),
            onBackground = Color.hsl(h, neutralS, 0.91f),
            surface = Color.hsl(h, neutralS * 1.2f, 0.08f),
            onSurface = Color.hsl(h, neutralS, 0.91f),
            onSurfaceVariant = Color.hsl(h, neutralS, 0.76f),
            surfaceVariant = Color.hsl(h, neutralS * 1.2f, 0.16f),
            surfaceContainerLowest = Color.hsl(h, neutralS * 1.2f, 0.05f),
            surfaceContainerLow = Color.hsl(h, neutralS * 1.2f, 0.11f),
            surfaceContainer = Color.hsl(h, neutralS * 1.25f, 0.14f),
            surfaceContainerHigh = Color.hsl(h, neutralS * 1.3f, 0.18f),
            surfaceContainerHighest = Color.hsl(h, neutralS * 1.3f, 0.22f),
            outline = Color.hsl(h, neutralS, 0.56f),
            outlineVariant = Color.hsl(h, neutralS, 0.27f),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
        )
    }
}

fun resolvePaletteColorScheme(
    palette: ThemePalette,
    customHue: Float,
    customSaturation: Float,
    darkTheme: Boolean,
): ColorScheme = when (palette) {
    ThemePalette.MINT_TEAL, ThemePalette.DYNAMIC ->
        if (darkTheme) ExpressiveDarkColors else ExpressiveLightColors
    ThemePalette.HYPER_BLUE -> buildSeededColorScheme(211f, 0.88f, darkTheme)
    ThemePalette.NEBULA_VIOLET -> buildSeededColorScheme(254f, 0.78f, darkTheme)
    ThemePalette.SUNSET_CORAL -> buildSeededColorScheme(8f, 0.78f, darkTheme)
    ThemePalette.AMBER_GOLD -> buildSeededColorScheme(34f, 0.84f, darkTheme)
    ThemePalette.SAKURA_ROSE -> buildSeededColorScheme(336f, 0.74f, darkTheme)
    ThemePalette.GRAPHITE -> buildSeededColorScheme(215f, 0.14f, darkTheme)
    ThemePalette.CUSTOM -> buildSeededColorScheme(customHue, customSaturation, darkTheme)
}

private val ExpressiveTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 21.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
)

@Composable
fun AutoLedgerTheme(
    appearance: AppearanceConfig = AppearanceConfig(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (appearance.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = when {
        appearance.palette == ThemePalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> resolvePaletteColorScheme(
            palette = appearance.palette,
            customHue = appearance.customHue,
            customSaturation = appearance.customSaturation,
            darkTheme = darkTheme,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalAppearanceConfig provides appearance,
        LocalIsDarkTheme provides darkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ExpressiveTypography,
            content = content,
        )
    }
}
