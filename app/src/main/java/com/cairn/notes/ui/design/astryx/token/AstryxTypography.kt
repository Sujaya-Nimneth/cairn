package com.cairn.notes.ui.design.astryx.token

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Astryx geometric type scale, mobile profile: 16sp base with a ~1.2 ratio.
 * Sizes are fixed by the design system; screens must not construct TextStyle
 * values of their own.
 */
@Immutable
data class AstryxTypography(
    val headingFamily: FontFamily,
    val bodyFamily: FontFamily,
    val codeFamily: FontFamily,
    val display1: TextStyle,
    val display2: TextStyle,
    val display3: TextStyle,
    val heading1: TextStyle,
    val heading2: TextStyle,
    val heading3: TextStyle,
    val heading4: TextStyle,
    val heading5: TextStyle,
    val heading6: TextStyle,
    val body: TextStyle,
    val large: TextStyle,
    val label: TextStyle,
    val supporting: TextStyle,
    val code: TextStyle,
) {
    fun heading(level: Int): TextStyle = when (level) {
        1 -> heading1
        2 -> heading2
        3 -> heading3
        4 -> heading4
        5 -> heading5
        else -> heading6
    }
}

fun astryxTypography(
    headingFamily: FontFamily,
    bodyFamily: FontFamily = FontFamily.SansSerif,
    codeFamily: FontFamily = FontFamily.Monospace,
): AstryxTypography {
    fun heading(size: Int, lineHeight: Int) = TextStyle(
        fontFamily = headingFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        letterSpacing = 0.sp,
    )

    fun display(size: Int, lineHeight: Int) = TextStyle(
        fontFamily = headingFamily,
        fontWeight = FontWeight.Normal,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        letterSpacing = (-0.4).sp,
    )

    return AstryxTypography(
        headingFamily = headingFamily,
        bodyFamily = bodyFamily,
        codeFamily = codeFamily,
        display1 = display(42, 50),
        display2 = display(36, 44),
        display3 = display(30, 38),
        heading1 = heading(26, 32),
        heading2 = heading(22, 28),
        heading3 = heading(19, 24),
        heading4 = heading(16, 22),
        heading5 = heading(14, 20),
        heading6 = heading(12, 16),
        body = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
        ),
        large = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 19.sp,
            lineHeight = 26.sp,
        ),
        label = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            lineHeight = 22.sp,
        ),
        supporting = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        ),
        code = TextStyle(
            fontFamily = codeFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 22.sp,
        ),
    )
}
