package com.autoledger.feature.ui

import com.autoledger.feature.ui.theme.AppearanceConfig
import com.autoledger.feature.ui.theme.ThemePalette
import com.autoledger.feature.ui.theme.buildSeededColorScheme
import com.autoledger.feature.ui.theme.resolvePaletteColorScheme
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppearanceThemeTest {

    @Test
    fun appearanceConfig_normalizesOutOfRangeValues() {
        val raw = AppearanceConfig(
            customHue = 450f,
            customSaturation = 2.0f,
            glassOpacity = 0.05f,
            backdropBlurDp = 99f,
            glassBorderAlpha = -0.3f,
        )
        val norm = raw.normalized()
        assertThat(norm.customHue).isEqualTo(360f)
        assertThat(norm.customSaturation).isEqualTo(1.0f)
        assertThat(norm.glassOpacity).isEqualTo(0.28f)
        assertThat(norm.backdropBlurDp).isEqualTo(48f)
        assertThat(norm.glassBorderAlpha).isEqualTo(0f)
    }

    @Test
    fun seededColorScheme_producesDistinctLightAndDarkSchemes() {
        val light = buildSeededColorScheme(hue = 211f, saturation = 0.85f, darkTheme = false)
        val dark = buildSeededColorScheme(hue = 211f, saturation = 0.85f, darkTheme = true)

        assertThat(light.surface).isNotEqualTo(dark.surface)
        assertThat(light.primary).isNotEqualTo(dark.primary)
        assertThat(light.primaryContainer).isNotEqualTo(dark.primaryContainer)
    }

    @Test
    fun defaultAppearanceConfig_matchesBundledReleasePreset() {
        val defaults = AppearanceConfig()
        assertThat(defaults.palette).isEqualTo(ThemePalette.MINT_TEAL)
        assertThat(defaults.customImagePath).isEqualTo(AppearanceConfig.DEFAULT_BACKDROP_ASSET_URI)
        assertThat(defaults.glassEnabled).isTrue()
        assertThat(defaults.glassOpacity).isEqualTo(0.46f)
        assertThat(defaults.backdropBlurDp).isEqualTo(6f)
        assertThat(defaults.glassBorderAlpha).isEqualTo(1.0f)
    }

    @Test
    fun resolvePaletteColorScheme_supportsAllPalettes() {
        ThemePalette.entries.forEach { palette ->
            val light = resolvePaletteColorScheme(palette, 180f, 0.7f, darkTheme = false)
            val dark = resolvePaletteColorScheme(palette, 180f, 0.7f, darkTheme = true)
            assertThat(light.primary).isNotEqualTo(light.surface)
            assertThat(dark.primary).isNotEqualTo(dark.surface)
        }
    }
}
