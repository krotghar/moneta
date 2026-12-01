package app.moneytracker.core.designsystem.icon

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.resources.Res
import app.moneytracker.core.designsystem.resources.material_symbols_rounded
import app.moneytracker.core.designsystem.resources.material_symbols_rounded_filled
import org.jetbrains.compose.resources.Font

private const val LIGATURE_WIDTH_LIMIT = 1.5f

/**
 * Material Symbols Rounded icon drawn by its ligature name (`"shopping_cart"`, `"event_repeat"`), so a
 * category icon stored as a string is rendered as is. [filled] — the filled glyph (active navigation item).
 * A name the font has no ligature for is replaced by [fallback]. The size is in dp and does not follow the user's font scale.
 */
@Composable
fun MtIcon(
    name: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    size: Dp = 24.dp,
    filled: Boolean = false,
    tint: Color = LocalContentColor.current,
    fallback: String = "category",
) {
    val font = Font(if (filled) Res.font.material_symbols_rounded_filled else Res.font.material_symbols_rounded)
    val family = remember(font) { FontFamily(font) }
    val fontSize = with(LocalDensity.current) { size.toSp() }
    val sizePx = with(LocalDensity.current) { size.toPx() }
    val style = TextStyle(
        color = tint,
        fontFamily = family,
        fontSize = fontSize,
        lineHeight = fontSize,
        textAlign = TextAlign.Center,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )
    val measurer = rememberTextMeasurer()
    // A name that is not a ligature of the font is drawn as letters and is much wider than one glyph.
    val shown = remember(name, fallback, family, fontSize) {
        val width = measurer.measure(name, style, maxLines = 1, softWrap = false).size.width
        if (width > sizePx * LIGATURE_WIDTH_LIMIT) fallback else name
    }
    Box(
        modifier.size(size).clearAndSetSemantics {
            if (contentDescription != null) {
                this.contentDescription = contentDescription
                role = Role.Image
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = shown,
            style = style,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Icons with a fixed meaning in the product; never use them for anything else. */
object MtIcons {
    const val PLANNED = "event_repeat"
    const val TRANSFER = "currency_exchange"
    const val POSTED = "check_circle"
    const val MANUAL = "edit"
    const val REFUND = "undo"
    const val WARNING = "warning"
    const val ERROR = "error"
}
