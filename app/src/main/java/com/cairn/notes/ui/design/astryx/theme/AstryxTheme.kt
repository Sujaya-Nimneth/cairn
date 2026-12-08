package com.cairn.notes.ui.design.astryx.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.ui.design.astryx.token.AstryxColors
import com.cairn.notes.ui.design.astryx.token.AstryxElevation
import com.cairn.notes.ui.design.astryx.token.AstryxShapes
import com.cairn.notes.ui.design.astryx.token.AstryxSizing
import com.cairn.notes.ui.design.astryx.token.AstryxSpacing
import com.cairn.notes.ui.design.astryx.token.AstryxTypography

private val LocalAstryxColors = staticCompositionLocalOf<AstryxColors> {
    error("AstryxTheme not provided")
}
private val LocalAstryxSpacing = staticCompositionLocalOf { AstryxSpacing() }
private val LocalAstryxShapes = staticCompositionLocalOf { AstryxShapes() }
private val LocalAstryxElevation = staticCompositionLocalOf { AstryxElevation() }
private val LocalAstryxSizing = staticCompositionLocalOf { AstryxSizing() }
private val LocalAstryxTypography = staticCompositionLocalOf<AstryxTypography> {
    error("AstryxTheme typography not provided")
}
private val LocalAstryxPreset = staticCompositionLocalOf { ThemePreset.NEUTRAL }
private val LocalAstryxDark = staticCompositionLocalOf { false }

/**
 * Astryx token accessors. This is the only visual API app code may use.
 */
object AstryxTheme {
    val colors: AstryxColors
        @Composable @ReadOnlyComposable get() = LocalAstryxColors.current

    val spacing: AstryxSpacing
        @Composable @ReadOnlyComposable get() = LocalAstryxSpacing.current

    val shapes: AstryxShapes
        @Composable @ReadOnlyComposable get() = LocalAstryxShapes.current

    val elevation: AstryxElevation
        @Composable @ReadOnlyComposable get() = LocalAstryxElevation.current

    val sizing: AstryxSizing
        @Composable @ReadOnlyComposable get() = LocalAstryxSizing.current

    val typography: AstryxTypography
        @Composable @ReadOnlyComposable get() = LocalAstryxTypography.current

    val preset: ThemePreset
        @Composable @ReadOnlyComposable get() = LocalAstryxPreset.current

    val isDark: Boolean
        @Composable @ReadOnlyComposable get() = LocalAstryxDark.current
}

/**
 * Provides a resolved Astryx theme. [darkTheme] must already account for
 * [com.cairn.notes.domain.model.DarkMode.SYSTEM]; Gothic ignores it.
 */
@Composable
fun AstryxTheme(
    preset: ThemePreset = ThemePreset.NEUTRAL,
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val effectiveDark = darkTheme || !preset.supportsLight
    val colors = remember(preset, effectiveDark) {
        AstryxThemes.colors(preset, effectiveDark)
    }
    val typography = remember(preset) { AstryxThemes.typography(preset) }

    CompositionLocalProvider(
        LocalAstryxColors provides colors,
        LocalAstryxSpacing provides AstryxSpacing(),
        LocalAstryxShapes provides AstryxShapes(),
        LocalAstryxElevation provides AstryxElevation(),
        LocalAstryxSizing provides AstryxSizing(),
        LocalAstryxTypography provides typography,
        LocalAstryxPreset provides preset,
        LocalAstryxDark provides effectiveDark,
        content = content,
    )
}
