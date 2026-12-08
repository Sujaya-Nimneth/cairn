package com.cairn.notes.ui.design.astryx.token

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Astryx elevation is graded by stacking order, not by decoration.
 * none → low (in-flow but distinct) → med (floats over page) → high (over all UI).
 */
@Immutable
data class AstryxElevation(
    val none: Dp = 0.dp,
    val low: Dp = 1.dp,
    val med: Dp = 3.dp,
    val high: Dp = 8.dp,
    val focusRing: Dp = 2.dp,
)
