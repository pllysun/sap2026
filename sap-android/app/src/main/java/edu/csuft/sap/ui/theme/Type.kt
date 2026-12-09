package edu.csuft.sap.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val MaterialTypography = Typography()

val AppTypography = MaterialTypography.copy(
    titleLarge = MaterialTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = MaterialTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = MaterialTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

internal val SapDateFont = FontFamily.Serif
