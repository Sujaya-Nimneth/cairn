package com.cairn.notes.ui.design.astryx.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.ui.design.astryx.token.AstryxColors
import com.cairn.notes.ui.design.astryx.token.AstryxTypography
import com.cairn.notes.ui.design.astryx.token.astryxTypography

/**
 * Astryx theme presets ported to Compose.
 *
 * The values below are resolved from the official Astryx theme sources
 * (Neutral, Stone, Matcha, Butter, Gothic) built locally with `astryx theme
 * build`. This file is the single raw-color boundary in the app; everything
 * else consumes semantic tokens.
 */
object AstryxThemes {

    fun colors(preset: ThemePreset, dark: Boolean): AstryxColors = when (preset) {
        ThemePreset.NEUTRAL -> if (dark) neutralDark() else neutralLight()
        ThemePreset.STONE -> if (dark) stoneDark() else stoneLight()
        ThemePreset.MATCHA -> if (dark) matchaDark() else matchaLight()
        ThemePreset.BUTTER -> if (dark) butterDark() else butterLight()
        ThemePreset.GOTHIC -> gothic()
    }

    fun typography(preset: ThemePreset): AstryxTypography = when (preset) {
        ThemePreset.NEUTRAL -> astryxTypography(
            headingFamily = FontFamily.SansSerif,
            bodyFamily = FontFamily.SansSerif,
        )
        ThemePreset.STONE -> astryxTypography(
            headingFamily = FontFamily.SansSerif,
            bodyFamily = FontFamily.SansSerif,
        )
        ThemePreset.MATCHA -> astryxTypography(
            headingFamily = FontFamily.Serif,
            bodyFamily = FontFamily.SansSerif,
        )
        ThemePreset.BUTTER -> astryxTypography(
            headingFamily = FontFamily.SansSerif,
            bodyFamily = FontFamily.SansSerif,
        )
        ThemePreset.GOTHIC -> astryxTypography(
            headingFamily = FontFamily.Serif,
            bodyFamily = FontFamily.SansSerif,
        )
    }

    // ---------------------------------------------------------------------
    // Neutral — restrained warm grays; content stays the focus.
    // ---------------------------------------------------------------------

    private fun neutralLight() = palette(
        isDark = false,
        body = 0xFFF1F1F1,
        surface = 0xFFFFFFFF,
        card = 0xFFFFFFFF,
        popover = 0xFFFFFFFF,
        muted = 0xFFF1F1F1,
        accent = 0xFF1B1B1B,
        accentMuted = 0xFFD4D4D4,
        onAccent = 0xFFFFFFFF,
        textPrimary = 0xFF000000,
        textSecondary = 0xFF474747,
        textDisabled = 0xFF919191,
        textAccent = 0xFF1B1B1B,
        border = 0x14000000,
        borderEmphasized = 0xFFD4D4D4,
        info = 0xFF0074E2, infoText = 0xFF042F97, onInfo = 0xFFFFFFFF,
        success = 0xFF198100, successText = 0xFF09441F, onSuccess = 0xFFFFFFFF,
        warning = 0xFFFFCE2F, warningText = 0xFF753F07, onWarning = 0xFF111111,
        error = 0xFFC9303A, errorText = 0xFF7B0210, onError = 0xFFFFFFFF,
        noteSeeds = NEUTRAL_SEEDS_LIGHT,
    )

    private fun neutralDark() = palette(
        isDark = true,
        body = 0xFF1B1B1B,
        surface = 0xFF262626,
        card = 0xFF1B1B1B,
        popover = 0xFF1B1B1B,
        muted = 0xFF1B1B1B,
        accent = 0xFFF1F1F1,
        accentMuted = 0xFF474747,
        onAccent = 0xFF111111,
        textPrimary = 0xFFFFFFFF,
        textSecondary = 0xFF9E9E9E,
        textDisabled = 0xFF525252,
        textAccent = 0xFFF1F1F1,
        border = 0x1AFFFFFF,
        borderEmphasized = 0xFF525252,
        info = 0xFF6D9CFE, infoText = 0xFFAFD7FF, onInfo = 0xFF111111,
        success = 0xFF64AF4C, successText = 0xFFA5F690, onSuccess = 0xFF111111,
        warning = 0xFFFFCE2F, warningText = 0xFFFBCE03, onWarning = 0xFF111111,
        error = 0xFFFF705D, errorText = 0xFFFFB2B8, onError = 0xFF111111,
        noteSeeds = NEUTRAL_SEEDS_DARK,
    )

    // ---------------------------------------------------------------------
    // Stone — warm stone and slate, earthy and understated.
    // ---------------------------------------------------------------------

    private fun stoneLight() = palette(
        isDark = false,
        body = 0xFFF0F0F7,
        surface = 0xFFFFFFFF,
        card = 0xFFFFFFFF,
        popover = 0xFFFFFFFF,
        muted = 0xFFE2E2E8,
        accent = 0xFF25252A,
        accentMuted = 0x1425252A,
        onAccent = 0xFFFFFFFF,
        textPrimary = 0xFF25252A,
        textSecondary = 0xFF5F5F64,
        textDisabled = 0xFFA8A8B0,
        textAccent = 0xFF25252A,
        border = 0xFFE2E2E8,
        borderEmphasized = 0xFF848489,
        info = 0xFF516074, infoText = 0xFF3A4757, onInfo = 0xFFFFFFFF,
        success = 0xFF354F31, successText = 0xFF2C4429, onSuccess = 0xFFFFFFFF,
        warning = 0xFF524818, warningText = 0xFF4A4114, onWarning = 0xFFFFFFFF,
        error = 0xFF603C37, errorText = 0xFF55342F, onError = 0xFFFFFFFF,
        noteSeeds = STONE_SEEDS_LIGHT,
    )

    private fun stoneDark() = palette(
        isDark = true,
        body = 0xFF101018,
        surface = 0xFF1B1B21,
        card = 0xFF25252A,
        popover = 0xFF302F36,
        muted = 0xFF3A3A42,
        accent = 0xFFF0F0F9,
        accentMuted = 0x20F0F0F9,
        onAccent = 0xFF25252A,
        textPrimary = 0xFFF0F0F9,
        textSecondary = 0xFFABABB3,
        textDisabled = 0xFF5E5E64,
        textAccent = 0xFFF0F0F9,
        border = 0x1AF0F0F9,
        borderEmphasized = 0xFF5E5E64,
        info = 0xFF9AADC7, infoText = 0xFFC7D5E8, onInfo = 0xFF25252A,
        success = 0xFFB3D0AF, successText = 0xFFC9E3C5, onSuccess = 0xFF1B1B21,
        warning = 0xFFD9C794, warningText = 0xFFE9DDB4, onWarning = 0xFF1B1B21,
        error = 0xFFE0BDB8, errorText = 0xFFF2D3CE, onError = 0xFF1B1B21,
        noteSeeds = STONE_SEEDS_DARK,
    )

    // ---------------------------------------------------------------------
    // Matcha — earthy greens, calm and organic.
    // ---------------------------------------------------------------------

    private fun matchaLight() = palette(
        isDark = false,
        body = 0xFFF0F0E0,
        surface = 0xFFFFFFFF,
        card = 0xFFFFFFFF,
        popover = 0xFFFFFFFF,
        muted = 0xFFF0F0E0,
        accent = 0xFF3E481D,
        accentMuted = 0x143E481D,
        onAccent = 0xFFFFFFFF,
        textPrimary = 0xFF3E481D,
        textSecondary = 0xFF5A6B2A,
        textDisabled = 0xFFA9B58E,
        textAccent = 0xFF3E481D,
        border = 0xFFDCE3CE,
        borderEmphasized = 0xFFB7C29E,
        info = 0xFF3A5E8C, infoText = 0xFF2C4A70, onInfo = 0xFFFFFFFF,
        success = 0xFF4D9900, successText = 0xFF365F00, onSuccess = 0xFF12140E,
        warning = 0xFFF2C000, warningText = 0xFF6B5500, onWarning = 0xFF3E481D,
        error = 0xFFFD0000, errorText = 0xFFA30000, onError = 0xFF12140E,
        noteSeeds = MATCHA_SEEDS_LIGHT,
    )

    private fun matchaDark() = palette(
        isDark = true,
        body = 0xFF12140E,
        surface = 0xFF1A1C14,
        card = 0xFF1E2016,
        popover = 0xFF3E481D,
        muted = 0xFF3E481D,
        accent = 0xFFC0CBA9,
        accentMuted = 0x20C0CBA9,
        onAccent = 0xFF3E481D,
        textPrimary = 0xFFC0CBA9,
        textSecondary = 0xFF94A468,
        textDisabled = 0xFF5A6440,
        textAccent = 0xFFC0CBA9,
        border = 0x1AC0CBA9,
        borderEmphasized = 0xFF5A6440,
        info = 0xFFA7C9E3, infoText = 0xFFC7E2F4, onInfo = 0xFF3E481D,
        success = 0xFF6DBF2A, successText = 0xFFA8E07C, onSuccess = 0xFF12140E,
        warning = 0xFFF6D066, warningText = 0xFFFBE59B, onWarning = 0xFF3E481D,
        error = 0xFFFF5C5C, errorText = 0xFFFFB0B0, onError = 0xFF12140E,
        noteSeeds = MATCHA_SEEDS_DARK,
    )

    // ---------------------------------------------------------------------
    // Butter — warm creamy yellows with a friendly blue accent.
    // ---------------------------------------------------------------------

    private fun butterLight() = palette(
        isDark = false,
        body = 0xFFFDFBE4,
        surface = 0xFFFFFFFF,
        card = 0xFFFFFFFF,
        popover = 0xFFFFFFFF,
        muted = 0xFFF3F2E2,
        accent = 0xFF225BFF,
        accentMuted = 0x33225BFF,
        onAccent = 0xFFFFFFFF,
        textPrimary = 0xFF1D1C11,
        textSecondary = 0xFF605F52,
        textDisabled = 0xFFADAC9E,
        textAccent = 0xFF225BFF,
        border = 0xFFE5E3D4,
        borderEmphasized = 0xFFC7C4B2,
        info = 0xFF225BFF, infoText = 0xFF1A45C4, onInfo = 0xFFFFFFFF,
        success = 0xFF004A05, successText = 0xFF003804, onSuccess = 0xFFFFFFFF,
        warning = 0xFF514700, warningText = 0xFF3E3600, onWarning = 0xFFFFF7C0,
        error = 0xFF821B00, errorText = 0xFF6B1600, onError = 0xFFFFECE7,
        noteSeeds = BUTTER_SEEDS_LIGHT,
    )

    private fun butterDark() = palette(
        isDark = true,
        body = 0xFF261A13,
        surface = 0xFF2E2117,
        card = 0xFF3A2A1F,
        popover = 0xFF3A2A1F,
        muted = 0xFF3A2A1F,
        accent = 0xFFFDEE8C,
        accentMuted = 0x40FDEE8C,
        onAccent = 0xFF1D1C11,
        textPrimary = 0xFFF3F2E2,
        textSecondary = 0xFFADAC9E,
        textDisabled = 0xFF605F52,
        textAccent = 0xFFFDEE8C,
        border = 0x1AF3F2E2,
        borderEmphasized = 0xFF939184,
        info = 0xFF81A9FF, infoText = 0xFFC3D4FF, onInfo = 0xFF1D1C11,
        success = 0xFF83BC82, successText = 0xFFBCE3BA, onSuccess = 0xFF013004,
        warning = 0xFFCDBE59, warningText = 0xFFE8DEA0, onWarning = 0xFF2C2600,
        error = 0xFFFFC5B5, errorText = 0xFFFFDCD2, onError = 0xFF4C0700,
        noteSeeds = BUTTER_SEEDS_DARK,
    )

    // ---------------------------------------------------------------------
    // Gothic — dark only. Deep blue-grays, editorial serif headings.
    // ---------------------------------------------------------------------

    private fun gothic() = palette(
        isDark = true,
        body = 0xFF101314,
        surface = 0xFF101314,
        card = 0xFF191D20,
        popover = 0xFF24292D,
        muted = 0xFF24292D,
        accent = 0xFFE8F1F6,
        accentMuted = 0x20E8F1F6,
        onAccent = 0xFF101314,
        textPrimary = 0xFFE8F1F6,
        textSecondary = 0xFF96A0AB,
        textDisabled = 0xFF495056,
        textAccent = 0xFFE8F1F6,
        border = 0x1AE8F1F6,
        borderEmphasized = 0xFF495056,
        info = 0xFF8AA1D8, infoText = 0xFFB9C8E8, onInfo = 0xFF101314,
        success = 0xFFB3C79A, successText = 0xFFD3E2C0, onSuccess = 0xFF101314,
        warning = 0xFFD3C490, warningText = 0xFFE8DCB4, onWarning = 0xFF101314,
        error = 0xFFC6A6A2, errorText = 0xFFE3C8C4, onError = 0xFF101314,
        noteSeeds = GOTHIC_SEEDS,
    )

    // ---------------------------------------------------------------------
    // Palette assembly
    // ---------------------------------------------------------------------

    private fun palette(
        isDark: Boolean,
        body: Long,
        surface: Long,
        card: Long,
        popover: Long,
        muted: Long,
        accent: Long,
        accentMuted: Long,
        onAccent: Long,
        textPrimary: Long,
        textSecondary: Long,
        textDisabled: Long,
        textAccent: Long,
        border: Long,
        borderEmphasized: Long,
        info: Long,
        infoText: Long,
        onInfo: Long,
        success: Long,
        successText: Long,
        onSuccess: Long,
        warning: Long,
        warningText: Long,
        onWarning: Long,
        error: Long,
        errorText: Long,
        onError: Long,
        noteSeeds: List<Long>,
    ): AstryxColors {
        val cardColor = Color(card)
        val tintAmount = if (isDark) 0.20f else 0.15f
        val noteSurfaces = buildList {
            add(cardColor)
            noteSeeds.forEach { seed ->
                add(lerp(cardColor, Color(seed), tintAmount))
            }
        }
        val mutedAlpha = if (isDark) 0.22f else 0.14f

        return AstryxColors(
            isDark = isDark,
            backgroundBody = Color(body),
            backgroundSurface = Color(surface),
            backgroundCard = cardColor,
            backgroundPopover = Color(popover),
            backgroundMuted = Color(muted),
            backgroundInverted = if (isDark) Color(0xFFF1F1F1) else Color(0xFF0A1317),
            accent = Color(accent),
            accentMuted = Color(accentMuted),
            onAccent = Color(onAccent),
            neutral = if (isDark) Color(0x1AFFFFFF) else Color(0x0F000000),
            textPrimary = Color(textPrimary),
            textSecondary = Color(textSecondary),
            textDisabled = Color(textDisabled),
            textAccent = Color(textAccent),
            onDark = Color(0xFFFFFFFF),
            onLight = Color(0xFF0A1317),
            iconPrimary = Color(textPrimary),
            iconSecondary = Color(textSecondary),
            iconDisabled = Color(textDisabled),
            iconAccent = Color(textAccent),
            border = Color(border),
            borderEmphasized = Color(borderEmphasized),
            overlay = if (isDark) Color(0x99111112) else Color(0x66011228),
            overlayHover = if (isDark) Color(0x0DFFFFFF) else Color(0x0D000000),
            overlayPressed = if (isDark) Color(0x1AFFFFFF) else Color(0x1A000000),
            info = Color(info),
            infoMuted = Color(info).copy(alpha = mutedAlpha),
            onInfo = Color(onInfo),
            textInfo = Color(infoText),
            success = Color(success),
            successMuted = Color(success).copy(alpha = mutedAlpha),
            onSuccess = Color(onSuccess),
            textSuccess = Color(successText),
            warning = Color(warning),
            warningMuted = Color(warning).copy(alpha = mutedAlpha),
            onWarning = Color(onWarning),
            textWarning = Color(warningText),
            error = Color(error),
            errorMuted = Color(error).copy(alpha = mutedAlpha),
            onError = Color(onError),
            textError = Color(errorText),
            noteSurfaces = noteSurfaces,
        )
    }

    private val NEUTRAL_SEEDS_LIGHT = listOf(
        0xFF3B82F6, 0xFF22A06B, 0xFFE2A400, 0xFFF27902, 0xFFE638B3,
        0xFF7952FF, 0xFF0DB7AF, 0xFF6A6A6A, 0xFFE3193B,
    )
    private val NEUTRAL_SEEDS_DARK = listOf(
        0xFF60A5FA, 0xFF34D399, 0xFFE2A400, 0xFFFB923C, 0xFFF472B6,
        0xFFA78BFA, 0xFF2DD4BF, 0xFF9CA3AF, 0xFFF87171,
    )
    private val STONE_SEEDS_LIGHT = listOf(
        0xFF6E8CA8, 0xFF6F8F68, 0xFFC2A85C, 0xFFC58A5C, 0xFFB97F9C,
        0xFF8F82A8, 0xFF6E9B8C, 0xFF7C7C84, 0xFFB5766C,
    )
    private val STONE_SEEDS_DARK = listOf(
        0xFF8FB3D9, 0xFF9BC48F, 0xFFD8C273, 0xFFD9A373, 0xFFCF93B0,
        0xFFA79BC4, 0xFF8FBFAE, 0xFF9A9AA3, 0xFFCF9083,
    )
    private val MATCHA_SEEDS_LIGHT = listOf(
        0xFF3A5E8C, 0xFF4D9900, 0xFFF2C000, 0xFFC47620, 0xFFC44A70,
        0xFF6B4A8C, 0xFF2E6B5A, 0xFF707E46, 0xFFFD0000,
    )
    private val MATCHA_SEEDS_DARK = listOf(
        0xFF6E9BC4, 0xFF6DBF2A, 0xFFF6D066, 0xFFD4903A, 0xFFE07A9A,
        0xFFB08ED4, 0xFF5AB898, 0xFF8A9A63, 0xFFFF7A7A,
    )
    private val BUTTER_SEEDS_LIGHT = listOf(
        0xFF225BFF, 0xFF5A9E58, 0xFFE0C840, 0xFFE08A3C, 0xFFD97BB8,
        0xFF9B6BD6, 0xFF3FAF9A, 0xFF8A8776, 0xFFD45B4A,
    )
    private val BUTTER_SEEDS_DARK = listOf(
        0xFF7FA4FF, 0xFF83BC82, 0xFFEEDF75, 0xFFE0A566, 0xFFE79BC4,
        0xFFB58BE0, 0xFF6FC7B4, 0xFF9C9988, 0xFFE88A78,
    )
    private val GOTHIC_SEEDS = listOf(
        0xFFA3B5D6, 0xFFB3C79A, 0xFFD3C490, 0xFFD3B89A, 0xFFC89AAB,
        0xFFB29BC4, 0xFFA3C2B6, 0xFF6E777E, 0xFFC6A6A2,
    )
}
