package com.cairn.notes.ui.design.astryx.token

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Astryx 4dp spacing scale. Components and screens must consume these tokens
 * instead of raw dp values.
 */
@Immutable
data class AstryxSpacing(
    val space0: Dp = 0.dp,
    val space0_5: Dp = 2.dp,
    val space1: Dp = 4.dp,
    val space1_5: Dp = 6.dp,
    val space2: Dp = 8.dp,
    val space3: Dp = 12.dp,
    val space4: Dp = 16.dp,
    val space5: Dp = 20.dp,
    val space6: Dp = 24.dp,
    val space7: Dp = 28.dp,
    val space8: Dp = 32.dp,
    val space9: Dp = 36.dp,
    val space10: Dp = 40.dp,
    val space11: Dp = 44.dp,
    val space12: Dp = 48.dp,
) {
    /** Standard screen gutter. */
    val gutter: Dp get() = space4

    /** Vertical rhythm between major page sections. */
    val sectionGap: Dp get() = space6

    /** Dense list row internal padding. */
    val rowVertical: Dp get() = space3
}
