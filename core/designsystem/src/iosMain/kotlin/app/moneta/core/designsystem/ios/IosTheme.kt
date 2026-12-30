package app.moneta.core.designsystem.ios

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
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
import app.moneta.core.designsystem.theme.CategoryColor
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
import platform.UIKit.UIFontTextStyleSubheadline
import platform.UIKit.UIFontTextStyleTitle3

/** The colours of the iOS design: the system ones and the few of Moneta. */
@Immutable
class IosColors internal constructor(val dark: Boolean, val sheet: Boolean) {
    val background = if (sheet) pick(0xFFF2F2F7, 0xFF1C1C1E) else pick(0xFFF2F2F7, 0xFF000000)
    val cell = if (sheet) pick(0xFFFFFFFF, 0xFF2C2C2E) else pick(0xFFFFFFFF, 0xFF1C1C1E)
    val pressed = pick(0xFFD1D1D6, 0xFF3A3A3C)
    val label = pick(0xFF000000, 0xFFFFFFFF)
    val secondary = pick(0x993C3C43, 0x99EBEBF5)
    val tertiary = pick(0x4D3C3C43, 0x4DEBEBF5)
    val separator = pick(0x293C3C43, 0x99545458)
    val fill = pick(0x1F787880, 0x5C787880)
    val tint = pick(0xFF1E6A5A, 0xFF6FCFB7)
    val onTint = pick(0xFFFFFFFF, 0xFF00201A)
    val red = pick(0xFFD70015, 0xFFFF6961)
    val orange = pick(0xFFB25000, 0xFFFFB340)
    val income = pick(0xFF1B6E2F, 0xFF4AA863)
    val destructive = Color(0xFFFF3B30)
    val segment = pick(0xFFFFFFFF, 0xFF636366)
    val keyboard = pick(0xFFD7D9DE, 0xFF2B2B2D)
    val key = pick(0xFFFFFFFF, 0xFF6B6B70)

    private val shared = monetaExtendedColors(dark)

    /** The circle of a category sign, the same as on Android and in the web version; what stands on it is [onCircle]. */
    fun circle(color: CategoryColor): Color = shared.category(color)
    val onCircle = monetaColorScheme(dark).onSurface

    /** The colour of a category where it has no circle: the choice of a colour, the widgets. */
    fun category(color: CategoryColor): Color = (if (dark) darkCategories else lightCategories)[color.ordinal]

    private fun pick(light: Long, night: Long) = Color(if (dark) night else light)

    companion object {
        /** The same colour for what is drawn without Compose: 0xAARRGGBB. */
        fun categoryArgb(color: CategoryColor, dark: Boolean): Long = (if (dark) darkCategories else lightCategories)[color.ordinal].toArgb().toLong() and 0xFFFFFFFF

        private val lightCategories = listOf(0xFF2B8A4B, 0xFF2F73C9, 0xFF966300, 0xFFCF4570, 0xFF7F5BD0, 0xFF138A93, 0xFF66727C, 0xFFB4531A).map(::Color)
        private val darkCategories = listOf(0xFF62D186, 0xFF7AB2FF, 0xFFF2BE4B, 0xFFFF8CAB, 0xFFB8A0FF, 0xFF5FD3DC, 0xFFAEB8C0, 0xFFFFA06B).map(::Color)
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

/** [sheet] — the content of a sheet, a step lighter in the dark. */
@Composable
fun IosTheme(sheet: Boolean = false, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val colors = remember(dark, sheet) { IosColors(dark, sheet) }
    val type = rememberIosType()
    CompositionLocalProvider(
        LocalIosColors provides colors,
        LocalIosType provides type,
        // The caret of the native text input is painted with the colour of the handles.
        LocalTextSelectionColors provides TextSelectionColors(handleColor = colors.tint, backgroundColor = colors.tint.copy(alpha = 0.2f)),
        // The sizes of IosType are already scaled.
        LocalDensity provides Density(density.density, fontScale = 1f),
        content = content,
    )
}
