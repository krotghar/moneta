package app.moneta.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Text styles by what the text is: the names and the weights are common, the sizes are of the platform. */
@Immutable
data class TextRoles(
    val title: TextStyle,
    val nav: TextStyle,
    val head: TextStyle,
    val row: TextStyle,
    val sub: TextStyle,
    val amount: TextStyle,
    val amountSecond: TextStyle,
    val envelope: TextStyle,
    val hero: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val chip: TextStyle,
    val small: TextStyle,
)

/** The sizes of the narrow and of the wide layout. */
@Immutable
internal data class TextRoleSet(val phone: TextRoles, val wide: TextRoles)

internal fun phoneTextRoles(family: FontFamily) = TextRoles(
    title = style(family, 24, 32, FontWeight.SemiBold),
    nav = style(family, 22, 28, FontWeight.SemiBold),
    head = style(family, 14, 20, FontWeight.SemiBold),
    row = style(family, 16, 24, FontWeight.Normal),
    sub = style(family, 12, 16, FontWeight.Normal),
    amount = style(family, 16, 20, FontWeight.SemiBold, tabular = true),
    amountSecond = style(family, 13, 16, FontWeight.Medium, tabular = true),
    envelope = style(family, 18, 24, FontWeight.SemiBold, tabular = true),
    hero = style(family, 28, 36, FontWeight.SemiBold, tabular = true),
    body = style(family, 14, 20, FontWeight.Normal),
    label = style(family, 14, 20, FontWeight.Medium),
    chip = style(family, 13, 18, FontWeight.Medium),
    small = style(family, 12, 16, FontWeight.Normal),
)

internal fun wideTextRoles(family: FontFamily) = TextRoles(
    title = style(family, 21, 28, FontWeight.SemiBold),
    nav = style(family, 21, 28, FontWeight.SemiBold),
    head = style(family, 14, 20, FontWeight.SemiBold),
    row = style(family, 14, 20, FontWeight.Normal),
    sub = style(family, 12, 16, FontWeight.Normal),
    amount = style(family, 14, 20, FontWeight.SemiBold, tabular = true),
    amountSecond = style(family, 13, 16, FontWeight.Medium, tabular = true),
    envelope = style(family, 14, 20, FontWeight.SemiBold, tabular = true),
    hero = style(family, 28, 36, FontWeight.SemiBold, tabular = true),
    body = style(family, 13, 18, FontWeight.Normal),
    label = style(family, 14, 20, FontWeight.Medium),
    chip = style(family, 13, 18, FontWeight.Medium),
    small = style(family, 12, 16, FontWeight.Normal),
)

/** The iPhone roles over the system styles, which have already grown with the text size of the user. */
internal fun iosTextRoles(
    largeTitle: TextStyle,
    headline: TextStyle,
    body: TextStyle,
    subheadline: TextStyle,
    footnote: TextStyle,
): TextRoles {
    // The large figure grows only once the text has outgrown it.
    val hero = maxOf(HERO_SIZE, body.fontSize.value * HERO_OVER_BODY)
    fun TextStyle.weight(weight: FontWeight) = copy(fontWeight = weight)
    fun TextStyle.figure(weight: FontWeight) = copy(fontWeight = weight, fontFeatureSettings = "tnum")
    return TextRoles(
        title = largeTitle.weight(FontWeight.SemiBold),
        nav = headline.weight(FontWeight.SemiBold),
        head = headline.weight(FontWeight.SemiBold),
        row = body.weight(FontWeight.Normal),
        sub = footnote.weight(FontWeight.Normal),
        amount = body.figure(FontWeight.SemiBold),
        amountSecond = footnote.figure(FontWeight.Medium),
        envelope = body.figure(FontWeight.SemiBold),
        hero = body.figure(FontWeight.SemiBold).copy(fontSize = hero.sp, lineHeight = (hero * HERO_LINE).sp, letterSpacing = 0.sp),
        body = subheadline.weight(FontWeight.Normal),
        label = subheadline.weight(FontWeight.Medium),
        chip = subheadline.weight(FontWeight.Normal),
        small = footnote.weight(FontWeight.Normal),
    )
}

private const val HERO_SIZE = 28f
private const val HERO_OVER_BODY = 1.2f
private const val HERO_LINE = 1.2f

internal val LocalTextRoles = staticCompositionLocalOf {
    TextRoleSet(phoneTextRoles(FontFamily.SansSerif), wideTextRoles(FontFamily.SansSerif))
}
