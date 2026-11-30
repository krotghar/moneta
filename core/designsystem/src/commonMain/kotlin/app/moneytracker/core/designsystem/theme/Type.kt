package app.moneytracker.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.moneytracker.core.designsystem.resources.Res
import app.moneytracker.core.designsystem.resources.noto_sans_armenian_medium
import app.moneytracker.core.designsystem.resources.noto_sans_armenian_regular
import app.moneytracker.core.designsystem.resources.noto_sans_armenian_semibold
import app.moneytracker.core.designsystem.resources.onest_bold
import app.moneytracker.core.designsystem.resources.onest_medium
import app.moneytracker.core.designsystem.resources.onest_regular
import app.moneytracker.core.designsystem.resources.onest_semibold
import org.jetbrains.compose.resources.Font

/** The "Суммы" group: digits are always tabular (`tnum`). */
@Immutable
data class AmountTypography(
    val hero: TextStyle,
    val large: TextStyle,
    val medium: TextStyle,
    val small: TextStyle,
)

@Immutable
internal data class FontFamilies(val sans: FontFamily, val armenian: FontFamily)

@Composable
internal fun rememberFontFamilies(): FontFamilies {
    val regular = Font(Res.font.onest_regular, FontWeight.Normal)
    val medium = Font(Res.font.onest_medium, FontWeight.Medium)
    val semibold = Font(Res.font.onest_semibold, FontWeight.SemiBold)
    val bold = Font(Res.font.onest_bold, FontWeight.Bold)
    val armRegular = Font(Res.font.noto_sans_armenian_regular, FontWeight.Normal)
    val armMedium = Font(Res.font.noto_sans_armenian_medium, FontWeight.Medium)
    val armSemibold = Font(Res.font.noto_sans_armenian_semibold, FontWeight.SemiBold)
    return remember(regular, medium, semibold, bold, armRegular, armMedium, armSemibold) {
        FontFamilies(
            sans = FontFamily(regular, medium, semibold, bold),
            armenian = FontFamily(armRegular, armMedium, armSemibold),
        )
    }
}

private fun style(
    family: FontFamily,
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
    letterSpacing: TextUnit = 0.sp,
    tabular: Boolean = false,
) = TextStyle(
    fontFamily = family,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight,
    letterSpacing = letterSpacing,
    fontFeatureSettings = if (tabular) "tnum" else null,
)

internal fun typography(family: FontFamily): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = family),
        displayMedium = base.displayMedium.copy(fontFamily = family),
        displaySmall = base.displaySmall.copy(fontFamily = family),
        headlineLarge = base.headlineLarge.copy(fontFamily = family),
        headlineMedium = base.headlineMedium.copy(fontFamily = family),
        headlineSmall = style(family, 24, 32, FontWeight.SemiBold),
        titleLarge = style(family, 22, 28, FontWeight.Medium),
        titleMedium = style(family, 16, 24, FontWeight.SemiBold),
        titleSmall = style(family, 14, 20, FontWeight.SemiBold),
        bodyLarge = style(family, 16, 24, FontWeight.Normal),
        bodyMedium = style(family, 14, 20, FontWeight.Normal),
        bodySmall = style(family, 12, 16, FontWeight.Normal),
        labelLarge = style(family, 14, 20, FontWeight.Medium),
        labelMedium = style(family, 12, 16, FontWeight.Medium),
        labelSmall = style(family, 11, 16, FontWeight.Medium, letterSpacing = 0.3.sp),
    )
}

internal fun amountTypography(family: FontFamily) = AmountTypography(
    hero = style(family, 44, 52, FontWeight.SemiBold, letterSpacing = (-0.5).sp, tabular = true),
    large = style(family, 28, 36, FontWeight.SemiBold, tabular = true),
    medium = style(family, 16, 24, FontWeight.SemiBold, tabular = true),
    small = style(family, 13, 18, FontWeight.Medium, tabular = true),
)

internal val LocalFontFamilies = staticCompositionLocalOf { FontFamilies(FontFamily.SansSerif, FontFamily.SansSerif) }

val LocalAmountTypography = staticCompositionLocalOf { amountTypography(FontFamily.SansSerif) }

internal const val DRAM_SIGN = '֏'

/**
 * Onest has no Armenian dram sign ֏: it is set in Noto Sans Armenian so it looks the same on every platform
 * instead of coming from whatever fallback font the system picks.
 */
@Composable
fun withCurrencyGlyphs(text: String): AnnotatedString {
    val armenian = LocalFontFamilies.current.armenian
    return remember(text, armenian) { currencyGlyphText(text, armenian) }
}

internal fun currencyGlyphText(text: String, armenian: FontFamily): AnnotatedString = buildAnnotatedString {
    text.forEach { char ->
        if (char == DRAM_SIGN) {
            pushStyle(SpanStyle(fontFamily = armenian, letterSpacing = 0.em))
            append(char)
            pop()
        } else {
            append(char)
        }
    }
}
