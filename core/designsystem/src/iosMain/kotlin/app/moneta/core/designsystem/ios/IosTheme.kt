package app.moneta.core.designsystem.ios

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.content.LocalRowLook
import app.moneta.core.designsystem.content.RowLook
import app.moneta.core.designsystem.theme.AmountTypography
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.FontFamilies
import app.moneta.core.designsystem.theme.MonetaThemeShell
import app.moneta.core.designsystem.theme.TextRoleSet
import app.moneta.core.designsystem.theme.TextRoles
import app.moneta.core.designsystem.theme.extendedColors
import app.moneta.core.designsystem.theme.iosTextRoles
import app.moneta.core.designsystem.theme.monetaColorScheme
import app.moneta.core.designsystem.theme.monetaExtendedColors
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIContentSizeCategoryDidChangeNotification
import platform.UIKit.UIFont
import platform.UIKit.UIFontTextStyle
import platform.UIKit.UIFontTextStyleBody
import platform.UIKit.UIFontTextStyleCaption1
import platform.UIKit.UIFontTextStyleFootnote
import platform.UIKit.UIFontTextStyleLargeTitle
import platform.UIKit.UIFontTextStyleSubheadline
import platform.UIKit.UIFontTextStyleTitle3

/** The colours of the iOS design: the system surfaces and the meaning colours of Moneta. */
@Immutable
class IosColors internal constructor(val dark: Boolean, val sheet: Boolean) {
    private val scheme = monetaColorScheme(dark)
    private val extended = monetaExtendedColors(dark)

    val background = if (sheet) pick(0xFFF2F2F7, 0xFF1C1C1E) else pick(0xFFF2F2F7, 0xFF000000)
    val cell = if (sheet) pick(0xFFFFFFFF, 0xFF2C2C2E) else pick(0xFFFFFFFF, 0xFF1C1C1E)
    val pressed = pick(0xFFD1D1D6, 0xFF3A3A3C)
    val label = pick(0xFF000000, 0xFFFFFFFF)
    val secondary = pick(0x993C3C43, 0x99EBEBF5)
    val tertiary = pick(0x4D3C3C43, 0x4DEBEBF5)
    val separator = pick(0x293C3C43, 0x99545458)
    val fill = pick(0x1F787880, 0x5C787880)
    val tint = scheme.primary
    val onTint = scheme.onPrimary
    val red = extended.budgetOver
    val orange = extended.budgetWarn
    val planned = extended.planned
    val income = extended.amountIncome
    val destructive = Color(0xFFFF3B30)
    val segment = pick(0xFFFFFFFF, 0xFF636366)
    val key = pick(0xFFFFFFFF, 0xFF737379)

    /** The colour of a category sign; its circle is the same colour at [CATEGORY_CIRCLE_ALPHA]. */
    fun category(color: CategoryColor): Color = extended.category(color)

    /** The common M3 roles over the system surfaces, for the common components. */
    internal fun materialScheme(): ColorScheme = scheme.copy(
        background = background,
        surface = background,
        surfaceContainerLowest = cell,
        surfaceContainerLow = cell,
        surfaceContainer = cell,
        surfaceContainerHigh = fill,
        surfaceContainerHighest = fill,
        surfaceVariant = fill,
        secondaryContainer = fill,
        onSurface = label,
        onBackground = label,
        onSecondaryContainer = label,
        onSurfaceVariant = secondary,
        outline = tertiary,
        outlineVariant = separator,
    )

    private fun pick(light: Long, night: Long) = Color(if (dark) night else light)

    companion object {
        /** The colour of a category sign for what is drawn without Compose: 0xAARRGGBB. */
        fun categoryArgb(color: CategoryColor, dark: Boolean): Long = monetaExtendedColors(dark).category(color).toArgb().toLong() and 0xFFFFFFFF
    }
}

/**
 * The text styles by the size the user has set in the system. Compose scales every style by one number of its own
 * (1.3 at xxxLarge, 1.8 at the largest), iOS has a curve for each: the sizes are asked from UIKit.
 */
@Immutable
class IosType internal constructor() {
    val body = style(UIFontTextStyleBody, tracking = -0.43f)
    val headline = body.copy(fontWeight = FontWeight.SemiBold)
    val subheadline = style(UIFontTextStyleSubheadline, tracking = -0.23f)
    val footnote = style(UIFontTextStyleFootnote, tracking = -0.08f)
    val caption = style(UIFontTextStyleCaption1, tracking = 0f)
    val title3 = style(UIFontTextStyleTitle3, tracking = -0.45f).copy(fontWeight = FontWeight.SemiBold)
    val largeTitle = style(UIFontTextStyleLargeTitle, tracking = 0.4f).copy(fontWeight = FontWeight.SemiBold)

    /** Up to xxxLarge a text of 17 grows by a third: from there on the rows change their layout. */
    val large: Boolean = body.fontSize.value > LARGE_FROM

    /** The accessibility sizes: a sign beside a text takes too much of the width. */
    val huge: Boolean = body.fontSize.value >= HUGE_FROM

    private fun style(name: UIFontTextStyle?, tracking: Float): TextStyle {
        val font = UIFont.preferredFontForTextStyle(name)
        return TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = font.pointSize.sp,
            lineHeight = font.lineHeight.let { it * LINE }.sp,
            letterSpacing = tracking.sp,
        )
    }

    private companion object {
        const val LARGE_FROM = 21f
        const val HUGE_FROM = 28f
        const val LINE = 1.08
    }
}

private val Double.sp: TextUnit get() = toFloat().sp

/** Digits of one width, for the columns of amounts. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private fun iosTypography(type: IosType): Typography = Typography().copy(
    titleLarge = type.headline,
    titleMedium = type.headline,
    titleSmall = type.headline,
    bodyLarge = type.body,
    bodyMedium = type.subheadline,
    bodySmall = type.footnote,
    labelLarge = type.subheadline,
    labelMedium = type.footnote,
    labelSmall = type.caption,
)

private fun iosAmountTypography(type: IosType, roles: TextRoles) = AmountTypography(
    hero = type.largeTitle.tabular().copy(fontWeight = FontWeight.Medium),
    large = roles.hero,
    medium = roles.amount,
    small = roles.amountSecond,
)

private val LocalIosColors = staticCompositionLocalOf { IosColors(dark = false, sheet = false) }
private val LocalIosType = staticCompositionLocalOf<IosType> { error("No IosTheme") }

object IosTheme {
    val colors: IosColors @Composable @ReadOnlyComposable get() = LocalIosColors.current
    val type: IosType @Composable @ReadOnlyComposable get() = LocalIosType.current
}

/** Follows the text size of the system: Compose itself takes a new one only when the screen is laid out anew. */
@Composable
private fun rememberIosType(): IosType {
    var type by remember { mutableStateOf(IosType()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(UIContentSizeCategoryDidChangeNotification, null, NSOperationQueue.mainQueue) { type = IosType() }
        onDispose { center.removeObserver(observer) }
    }
    return type
}

private val iosRowLook = RowLook.Ios.copy(stackedFit = { WordFit(it) })

/** [sheet] — the content of a sheet, a step lighter in the dark. */
@Composable
fun IosTheme(sheet: Boolean = false, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val colors = remember(dark, sheet) { IosColors(dark, sheet) }
    val type = rememberIosType()
    val indication = LocalIndication.current
    val scheme = remember(colors) { colors.materialScheme() }
    val extended = remember(scheme) { extendedColors(scheme, dark) }
    val typography = remember(type) { iosTypography(type) }
    val roles = remember(type) { iosTextRoles(type.largeTitle, type.headline, type.body, type.subheadline, type.footnote) }
    val amounts = remember(type, roles) { iosAmountTypography(type, roles) }
    CompositionLocalProvider(
        LocalIosColors provides colors,
        LocalIosType provides type,
        LocalRowLook provides iosRowLook,
        // The sizes of IosType are already scaled.
        LocalDensity provides Density(density.density, fontScale = 1f),
    ) {
        // The system font: Onest is loaded by the public MonetaTheme only.
        MonetaThemeShell(scheme, extended, typography, amounts, TextRoleSet(roles, roles), FontFamilies(FontFamily.Default, FontFamily.Default)) {
            CompositionLocalProvider(
                // Material would bring its ripple.
                LocalIndication provides indication,
                // The caret of the native text input is painted with the colour of the handles.
                LocalTextSelectionColors provides TextSelectionColors(handleColor = colors.tint, backgroundColor = colors.tint.copy(alpha = 0.2f)),
                content = content,
            )
        }
    }
}
