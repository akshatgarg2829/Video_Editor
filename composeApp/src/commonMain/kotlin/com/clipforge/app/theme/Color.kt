package com.clipforge.app.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Design tokens shared with the Figma file and the clickable prototype. */
object CfColors {
    val Background = Color(0xFF0B0B12)
    val Surface = Color(0xFF15151F)
    val Elevated = Color(0xFF1E1E2B)
    val Border = Color(0xFF2A2A3A)

    val TextPrimary = Color(0xFFF4F4F8)
    val TextSecondary = Color(0xFF9A9AB0)
    val TextTertiary = Color(0xFF8B8BA3)

    val Primary = Color(0xFF7C5CFF)
    /** Lighter violet for text and links on dark surfaces (meets 4.5:1). */
    val PrimaryText = Color(0xFFA08BFF)
    val Accent = Color(0xFFFF4D8D)
    /** Darker pink used at the end of the brand gradient so white text stays readable. */
    val AccentDeep = Color(0xFFD6336C)

    val Cyan = Color(0xFF22D3EE)
    val Lime = Color(0xFFA3E635)
    val Amber = Color(0xFFFBBF24)
    val Success = Color(0xFF34D399)
    val Error = Color(0xFFF87171)
}

object CfBrush {
    val Brand: Brush = Brush.horizontalGradient(listOf(CfColors.Primary, CfColors.AccentDeep))
    val BrandDiagonal: Brush = Brush.linearGradient(listOf(CfColors.Primary, CfColors.AccentDeep))
}
