package edu.csuft.sap.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val MaterialTypography = Typography()

val AppTypography = MaterialTypography.copy(
    titleLarge = MaterialTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = MaterialTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = MaterialTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

internal val SapDateFont = FontFamily.Serif

internal fun String.withSapDateDigits() = buildAnnotatedString {
    var last = 0
    Regex("[0-9]+").findAll(this@withSapDateDigits).forEach { number ->
        append(this@withSapDateDigits.substring(last, number.range.first))
        withStyle(SpanStyle(fontFamily = SapDateFont)) { append(number.value) }
        last = number.range.last + 1
    }
    append(this@withSapDateDigits.substring(last))
}
