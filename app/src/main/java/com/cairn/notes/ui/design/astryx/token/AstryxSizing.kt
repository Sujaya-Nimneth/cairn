package com.cairn.notes.ui.design.astryx.token

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Component sizing tokens: controls, icons, chrome, and content budgets. */
@Immutable
data class AstryxSizing(
    val touchTarget: Dp = 48.dp,
    val controlSm: Dp = 36.dp,
    val controlMd: Dp = 44.dp,
    val controlLg: Dp = 52.dp,
    val iconSm: Dp = 16.dp,
    val iconMd: Dp = 20.dp,
    val iconLg: Dp = 24.dp,
    val iconXl: Dp = 32.dp,
    val topBar: Dp = 64.dp,
    val drawerWidth: Dp = 300.dp,
    val railWidth: Dp = 88.dp,
    val fab: Dp = 56.dp,
    val fabSmall: Dp = 44.dp,
    val border: Dp = 1.dp,
    val focusRing: Dp = 2.dp,
    val contentMaxWidth: Dp = 1200.dp,
    val editorMaxWidth: Dp = 760.dp,
    val authMaxWidth: Dp = 420.dp,
    val noteMinHeight: Dp = 64.dp,
    val editorBodyMinHeight: Dp = 240.dp,
    val expandedBreakpoint: Dp = 840.dp,
    val gridThreeBreakpoint: Dp = 840.dp,
    val gridFourBreakpoint: Dp = 1200.dp,
) {
    fun controlHeight(size: AstryxControlSize): Dp = when (size) {
        AstryxControlSize.SMALL -> controlSm
        AstryxControlSize.MEDIUM -> controlMd
        AstryxControlSize.LARGE -> controlLg
    }
}

enum class AstryxControlSize { SMALL, MEDIUM, LARGE }
