package com.autoledger.feature.ui.theme

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

enum class ThemePalette(val label: String, val previewHex: Long) {
    DYNAMIC("系统壁纸", 0xFF1E6551),
    MINT_TEAL("薄荷青绿", 0xFF1E6551),
    HYPER_BLUE("澎湃天蓝", 0xFF0D84FF),
    NEBULA_VIOLET("星河紫韵", 0xFF7C5CFF),
    SUNSET_CORAL("落日珊瑚", 0xFFE55947),
    AMBER_GOLD("琥珀流金", 0xFFD97706),
    SAKURA_ROSE("樱花粉霞", 0xFFDB4B82),
    GRAPHITE("极夜石墨", 0xFF475569),
    CUSTOM("自定义色相", 0xFF00BCD4),
}

enum class BackgroundStyle(val label: String, val subtitle: String) {
    HYPER_DAWN("澎湃晨曦", "柔光弥散渐变"),
    AURORA_MESH("极光弥散", "随主题色联动"),
    NEBULA_FLOW("星云流体", "层次光带流动"),
    GLACIER_MIST("冰川薄雾", "清透微光雾感"),
    SOLID("极简纯色", "回归纯粹底色"),
    CUSTOM_IMAGE("自定义图片", "相册壁纸毛玻璃"),
}

enum class IconStyle(val label: String, val subtitle: String) {
    HYPER_GLASS("澎湃玻璃", "渐变光感 + 玻璃光边"),
    SOFT_TONAL("柔和拟态", "柔和浅底圆润图标"),
    MINIMAL_OUTLINE("极简线条", "轻盈描边轮廓"),
}

data class AppearanceConfig(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val palette: ThemePalette = ThemePalette.MINT_TEAL,
    val customHue: Float = 210f,
    val customSaturation: Float = 0.72f,
    val backgroundStyle: BackgroundStyle = BackgroundStyle.CUSTOM_IMAGE,
    val customImagePath: String? = DEFAULT_BACKDROP_ASSET_URI,
    val iconStyle: IconStyle = IconStyle.HYPER_GLASS,
    val glassEnabled: Boolean = true,
    val glassOpacity: Float = 0.46f,
    val backdropBlurDp: Float = 6f,
    val glassBorderAlpha: Float = 1.0f,
    val floatingGlassNavBar: Boolean = true,
    val capsuleMotionEnabled: Boolean = true,
) {
    fun normalized(): AppearanceConfig = copy(
        customHue = customHue.coerceIn(0f, 360f),
        customSaturation = customSaturation.coerceIn(0.20f, 1.0f),
        glassOpacity = glassOpacity.coerceIn(0.28f, 0.96f),
        backdropBlurDp = backdropBlurDp.coerceIn(0f, 48f),
        glassBorderAlpha = glassBorderAlpha.coerceIn(0f, 1.0f),
    )

    companion object {
        const val ASSET_URI_PREFIX = "asset://"
        const val DEFAULT_BACKDROP_ASSET_URI = "asset://default_backdrop.jpg"
    }
}

@Singleton
class AppearanceRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(loadFromPrefs())
    val config: StateFlow<AppearanceConfig> = _config.asStateFlow()

    fun update(transform: (AppearanceConfig) -> AppearanceConfig) {
        val next = transform(_config.value).normalized()
        _config.value = next
        saveToPrefs(next)
    }

    fun resetToHyperOsDefault() {
        val next = AppearanceConfig()
        _config.value = next
        saveToPrefs(next)
    }

    suspend fun importCustomBackgroundImage(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "appearance").apply { mkdirs() }
            val dest = File(dir, "custom_backdrop_${System.currentTimeMillis()}.img")
            // Clean up older custom backdrop files
            dir.listFiles()?.forEach { old ->
                if (old.name.startsWith("custom_backdrop_")) {
                    old.delete()
                }
            }
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: error("无法读取所选图片")

            val path = dest.absolutePath
            update {
                it.copy(
                    customImagePath = path,
                    backgroundStyle = BackgroundStyle.CUSTOM_IMAGE,
                    glassEnabled = true,
                )
            }
            path
        }
    }

    fun clearCustomBackgroundImage() {
        _config.value.customImagePath?.let { path ->
            if (!path.startsWith(AppearanceConfig.ASSET_URI_PREFIX)) {
                runCatching { File(path).delete() }
            }
        }
        update {
            it.copy(
                customImagePath = null,
                backgroundStyle = if (it.backgroundStyle == BackgroundStyle.CUSTOM_IMAGE) {
                    BackgroundStyle.HYPER_DAWN
                } else {
                    it.backgroundStyle
                },
            )
        }
    }

    private fun loadFromPrefs(): AppearanceConfig {
        val themeMode = prefs.getString(KEY_THEME_MODE, null)
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
            ?: ThemeMode.SYSTEM
        val palette = prefs.getString(KEY_PALETTE, null)
            ?.let { name -> ThemePalette.entries.firstOrNull { it.name == name } }
            ?: ThemePalette.MINT_TEAL
        val bgStyle = prefs.getString(KEY_BG_STYLE, null)
            ?.let { name -> BackgroundStyle.entries.firstOrNull { it.name == name } }
            ?: BackgroundStyle.CUSTOM_IMAGE
        val iconStyle = prefs.getString(KEY_ICON_STYLE, null)
            ?.let { name -> IconStyle.entries.firstOrNull { it.name == name } }
            ?: IconStyle.HYPER_GLASS
        val imagePath = if (!prefs.contains(KEY_CUSTOM_IMAGE_PATH)) {
            AppearanceConfig.DEFAULT_BACKDROP_ASSET_URI
        } else {
            prefs.getString(KEY_CUSTOM_IMAGE_PATH, "")
                ?.takeIf { raw ->
                    raw.isNotBlank() && (
                        raw.startsWith(AppearanceConfig.ASSET_URI_PREFIX) || File(raw).exists()
                    )
                }
        }

        return AppearanceConfig(
            themeMode = themeMode,
            palette = palette,
            customHue = prefs.getFloat(KEY_CUSTOM_HUE, 210f),
            customSaturation = prefs.getFloat(KEY_CUSTOM_SATURATION, 0.72f),
            backgroundStyle = if (bgStyle == BackgroundStyle.CUSTOM_IMAGE && imagePath == null) {
                BackgroundStyle.HYPER_DAWN
            } else {
                bgStyle
            },
            customImagePath = imagePath,
            iconStyle = iconStyle,
            glassEnabled = prefs.getBoolean(KEY_GLASS_ENABLED, true),
            glassOpacity = prefs.getFloat(KEY_GLASS_OPACITY, 0.46f),
            backdropBlurDp = prefs.getFloat(KEY_BACKDROP_BLUR_DP, 6f),
            glassBorderAlpha = prefs.getFloat(KEY_GLASS_BORDER_ALPHA, 1.0f),
            floatingGlassNavBar = prefs.getBoolean(KEY_FLOATING_NAV_BAR, true),
            capsuleMotionEnabled = prefs.getBoolean(KEY_CAPSULE_MOTION_ENABLED, true),
        ).normalized()
    }

    private fun saveToPrefs(c: AppearanceConfig) {
        prefs.edit()
            .putString(KEY_THEME_MODE, c.themeMode.name)
            .putString(KEY_PALETTE, c.palette.name)
            .putFloat(KEY_CUSTOM_HUE, c.customHue)
            .putFloat(KEY_CUSTOM_SATURATION, c.customSaturation)
            .putString(KEY_BG_STYLE, c.backgroundStyle.name)
            .putString(KEY_CUSTOM_IMAGE_PATH, c.customImagePath.orEmpty())
            .putString(KEY_ICON_STYLE, c.iconStyle.name)
            .putBoolean(KEY_GLASS_ENABLED, c.glassEnabled)
            .putFloat(KEY_GLASS_OPACITY, c.glassOpacity)
            .putFloat(KEY_BACKDROP_BLUR_DP, c.backdropBlurDp)
            .putFloat(KEY_GLASS_BORDER_ALPHA, c.glassBorderAlpha)
            .putBoolean(KEY_FLOATING_NAV_BAR, c.floatingGlassNavBar)
            .putBoolean(KEY_CAPSULE_MOTION_ENABLED, c.capsuleMotionEnabled)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "autoledger_appearance_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_PALETTE = "palette"
        private const val KEY_CUSTOM_HUE = "custom_hue"
        private const val KEY_CUSTOM_SATURATION = "custom_saturation"
        private const val KEY_BG_STYLE = "bg_style"
        private const val KEY_CUSTOM_IMAGE_PATH = "custom_image_path"
        private const val KEY_ICON_STYLE = "icon_style"
        private const val KEY_GLASS_ENABLED = "glass_enabled"
        private const val KEY_GLASS_OPACITY = "glass_opacity"
        private const val KEY_BACKDROP_BLUR_DP = "backdrop_blur_dp"
        private const val KEY_GLASS_BORDER_ALPHA = "glass_border_alpha"
        private const val KEY_FLOATING_NAV_BAR = "floating_nav_bar"
        private const val KEY_CAPSULE_MOTION_ENABLED = "capsule_motion_enabled"
    }
}
