package app.moneta.core.designsystem.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money

/** Kind of the note under an envelope. */
enum class EnvelopeNoteKind {
    /** «↻ ожидается 8 000 ֏ сегодня» — recurring operations, for reference only. */
    Planned,

    /** «не хватит 650 ֏ на регулярные» — expected recurring operations exceed the available amount. */
    Warning,

    /** «перерасход». */
    Overspent,

    /** «перерасход N ֏ покрыт родителем» — the overspending is covered by the parent's own money. */
    Covered,
}

data class EnvelopeNote(val kind: EnvelopeNoteKind, val text: String)

/** An envelope or a group of them in the month; [caption] may be empty. */
data class EnvelopeRowUi(
    val title: String,
    val caption: String,
    val note: EnvelopeNote?,
    val amount: Money,
    val icon: String,
    val color: CategoryColor,
)

/**
 * The content of an envelope row: the sign, the name with what is under it and what is left, centred on the whole
 * height. [expanded] is not null for a group with subcategories: the arrow after the name, [onToggle] of its own.
 * [chevron] — the row opens something. [stacked] — the amount goes under the texts and everything wraps.
 */
@Composable
fun EnvelopeRowContent(
    row: EnvelopeRowUi,
    stacked: Boolean,
    modifier: Modifier = Modifier,
    showAvatar: Boolean = !stacked,
    expanded: Boolean? = null,
    onToggle: () -> Unit = {},
    chevron: Boolean = false,
) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val roles = MonetaTheme.roles
    val look = rowLook()
    val amountColor = when {
        row.amount.amountMinor > 0 -> extended.budgetOk
        row.amount.amountMinor == 0L -> colors.onSurfaceVariant
        else -> extended.budgetOver
    }
    val amount = formatAmount(row.amount, AmountSign.Auto)
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showAvatar) CategoryAvatar(row.icon, row.color, size = look.envelopeAvatar, iconSize = look.envelopeIcon)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                val title = roles.row.copy(fontWeight = FontWeight.Medium)
                Box(Modifier.weight(1f, fill = false)) {
                    if (stacked) {
                        StackedTitle(row.title, title, colors.onSurface)
                    } else {
                        Text(row.title, style = title, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (expanded != null) ExpandArrow(expanded, look.touch, onToggle)
            }
            if (row.caption.isNotEmpty()) {
                Text(
                    withCurrencyGlyphs(row.caption),
                    style = roles.sub.tight(look),
                    color = colors.onSurfaceVariant,
                )
            }
            row.note?.let { EnvelopeNoteLine(it, stacked) }
            if (stacked) StackedAmount(amount, roles.envelope, amountColor)
        }
        if (!stacked || chevron) {
            // The pale one stands close to the amount and reaches into the margin of the row.
            Row(horizontalArrangement = Arrangement.spacedBy(if (look.paleChevron) 2.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) {
                    Text(withCurrencyGlyphs(amount), style = roles.envelope, color = amountColor, maxLines = 1, softWrap = false)
                }
                if (chevron && look.paleChevron) {
                    Box(Modifier.reaching(PALE_REACH)) { MtIcon("chevron_right", size = 20.dp, tint = colors.outline) }
                } else if (chevron) {
                    MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

private fun TextStyle.tight(look: RowLook): TextStyle = copy(
    fontFeatureSettings = "tnum",
    letterSpacing = if (look.envelopeTracking.isSpecified) look.envelopeTracking else letterSpacing,
)

private val PALE_REACH = 6.dp

/** Takes [by] less room than it draws on, at its end. */
private fun Modifier.reaching(by: Dp) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width - by.roundToPx(), placeable.height) { placeable.place(0, 0) }
}

/** Pressed on [touch] around a 20 dp sign, without making the line of the name higher. */
@Composable
private fun ExpandArrow(expanded: Boolean, touch: Dp, onToggle: () -> Unit) {
    Box(
        Modifier
            .layout { measurable, _ ->
                val side = touch.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(side, side))
                val width = 20.dp.roundToPx()
                layout(width, 0) { placeable.place((width - side) / 2, -side / 2) }
            }
            .size(touch)
            .clip(MtShapes.full)
            .clickable(role = Role.Button, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(
            if (expanded) "expand_less" else "expand_more",
            size = 20.dp,
            tint = MonetaTheme.colors.onSurfaceVariant,
            contentDescription = if (expanded) "Свернуть подкатегории" else "Показать подкатегории",
        )
    }
}

/** The note of an envelope: a sign and words of its kind; [stacked] — the sign grows with the text. */
@Composable
fun EnvelopeNoteLine(note: EnvelopeNote, stacked: Boolean, modifier: Modifier = Modifier) {
    val look = rowLook()
    val extended = MonetaTheme.extendedColors
    val (icon, color) = when (note.kind) {
        EnvelopeNoteKind.Planned -> MtIcons.PLANNED to extended.planned
        EnvelopeNoteKind.Warning -> MtIcons.WARNING to extended.budgetWarn
        EnvelopeNoteKind.Overspent -> MtIcons.ERROR to extended.budgetOver
        EnvelopeNoteKind.Covered -> "check_circle" to extended.budgetOk
    }
    val style = MonetaTheme.roles.sub.tight(look)
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    val size = if (stacked) 22.dp else 14.dp
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Box(Modifier.height(maxOf(line, size)), contentAlignment = Alignment.Center) {
            MtIcon(icon, size = size, tint = color)
        }
        Text(withCurrencyGlyphs(note.text), style = style, color = color)
    }
}
