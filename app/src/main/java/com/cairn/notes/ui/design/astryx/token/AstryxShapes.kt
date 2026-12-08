package com.cairn.notes.ui.design.astryx.token

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp

/** Astryx radius scale: inner → element → container → page, plus pill. */
@Immutable
data class AstryxShapes(
    val none: RoundedCornerShape = RoundedCornerShape(0.dp),
    val inner: RoundedCornerShape = RoundedCornerShape(4.dp),
    val element: RoundedCornerShape = RoundedCornerShape(8.dp),
    val container: RoundedCornerShape = RoundedCornerShape(12.dp),
    val page: RoundedCornerShape = RoundedCornerShape(28.dp),
    val chat: RoundedCornerShape = RoundedCornerShape(28.dp),
    val sheet: RoundedCornerShape = RoundedCornerShape(
        topStart = 28.dp,
        topEnd = 28.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp,
    ),
    val full: RoundedCornerShape = RoundedCornerShape(percent = 50),
) {
    /** Interactive controls: buttons, inputs, chips. */
    val control: RoundedCornerShape get() = element

    /** Content containers: cards, sheets, dialogs. */
    val card: RoundedCornerShape get() = container
}
