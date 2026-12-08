package com.cairn.notes.ui.design.astryx.token

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.cairn.notes.domain.model.NoteTint

enum class AstryxStatus {
    NEUTRAL,
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
}

/**
 * Semantic Astryx color roles. Values are resolved for a single mode by a
 * preset; consumers never branch on light/dark themselves.
 */
@Immutable
data class AstryxColors(
    val isDark: Boolean,
    val backgroundBody: Color,
    val backgroundSurface: Color,
    val backgroundCard: Color,
    val backgroundPopover: Color,
    val backgroundMuted: Color,
    val backgroundInverted: Color,
    val accent: Color,
    val accentMuted: Color,
    val onAccent: Color,
    val neutral: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val textAccent: Color,
    val onDark: Color,
    val onLight: Color,
    val iconPrimary: Color,
    val iconSecondary: Color,
    val iconDisabled: Color,
    val iconAccent: Color,
    val border: Color,
    val borderEmphasized: Color,
    val overlay: Color,
    val overlayHover: Color,
    val overlayPressed: Color,
    val info: Color,
    val infoMuted: Color,
    val onInfo: Color,
    val textInfo: Color,
    val success: Color,
    val successMuted: Color,
    val onSuccess: Color,
    val textSuccess: Color,
    val warning: Color,
    val warningMuted: Color,
    val onWarning: Color,
    val textWarning: Color,
    val error: Color,
    val errorMuted: Color,
    val onError: Color,
    val textError: Color,
    val noteSurfaces: List<Color>,
) {
    fun noteSurface(tint: NoteTint): Color =
        noteSurfaces.getOrElse(tint.index) { backgroundCard }

    fun statusFill(status: AstryxStatus): Color = when (status) {
        AstryxStatus.NEUTRAL -> neutral
        AstryxStatus.INFO -> info
        AstryxStatus.SUCCESS -> success
        AstryxStatus.WARNING -> warning
        AstryxStatus.ERROR -> error
    }

    fun statusMuted(status: AstryxStatus): Color = when (status) {
        AstryxStatus.NEUTRAL -> backgroundMuted
        AstryxStatus.INFO -> infoMuted
        AstryxStatus.SUCCESS -> successMuted
        AstryxStatus.WARNING -> warningMuted
        AstryxStatus.ERROR -> errorMuted
    }

    fun statusText(status: AstryxStatus): Color = when (status) {
        AstryxStatus.NEUTRAL -> textSecondary
        AstryxStatus.INFO -> textInfo
        AstryxStatus.SUCCESS -> textSuccess
        AstryxStatus.WARNING -> textWarning
        AstryxStatus.ERROR -> textError
    }

    fun statusOn(status: AstryxStatus): Color = when (status) {
        AstryxStatus.NEUTRAL -> textPrimary
        AstryxStatus.INFO -> onInfo
        AstryxStatus.SUCCESS -> onSuccess
        AstryxStatus.WARNING -> onWarning
        AstryxStatus.ERROR -> onError
    }
}
