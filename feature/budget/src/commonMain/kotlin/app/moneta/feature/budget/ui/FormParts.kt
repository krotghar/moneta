package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.MoveEndUi

private val ICON_SLOT = 24.dp
private val END_AVATAR = 36.dp
private val FIELD_MIN_WIDTH = 112.dp
private val FIELD_HEIGHT = 40.dp

/** The inside of the plate of the free money: its container and margins are of the platform. */
@Composable
internal fun FreePlateContent(plate: FreePlateUi, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    val content = if (plate.short) colors.onErrorContainer else colors.onSurface
    val roles = MonetaTheme.roles
    Row(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(ICON_SLOT), contentAlignment = Alignment.Center) {
            MtIcon(plate.icon, size = 20.dp, tint = if (plate.short) content else colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(withCurrencyGlyphs(plate.title), style = roles.body.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = content)
            Text(withCurrencyGlyphs(plate.detail), style = roles.sub.copy(fontFeatureSettings = "tnum"), color = content)
        }
    }
}

/**
 * «Доступно после правки» with what it is made of; [chevron] is absent when the row opens nothing, [stacked] — the sum
 * goes under the words, for a large font.
 */
@Composable
internal fun AvailableAfterContent(formula: String, amount: Money, chevron: Color?, modifier: Modifier = Modifier, stacked: Boolean = false) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val roles = MonetaTheme.roles
    val sum = @Composable {
        Text(
            withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
            style = roles.amount,
            color = when {
                amount.amountMinor > 0 -> extended.budgetOk
                amount.amountMinor < 0 -> extended.budgetOver
                else -> colors.onSurfaceVariant
            },
            softWrap = false,
            maxLines = 1,
        )
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(AFTER_EDIT_TITLE, style = roles.row, color = colors.onSurface)
            // A line must not break inside a sum, and it does at the thousands separator.
            Text(formula.replace("\u2006\u2060", "\u00A0"), style = roles.sub.copy(fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
            if (stacked) sum()
        }
        if (!stacked) sum()
        if (chevron != null) MtIcon("chevron_right", size = 20.dp, tint = chevron)
    }
}

/**
 * The inside of «Откуда» / «Куда»: the chosen end with what it has and what it becomes after the move, or a call to
 * choose one. [stacked] — the figures go under the name, for a large font.
 */
@Composable
internal fun MoveEndContent(label: String, end: MoveEndUi?, after: Money?, chevron: Color, modifier: Modifier = Modifier, stacked: Boolean = false) {
    val colors = MonetaTheme.colors
    val roles = MonetaTheme.roles
    val figures = @Composable { align: Alignment.Horizontal ->
        if (end != null) {
            Column(horizontalAlignment = align) {
                Text(
                    withCurrencyGlyphs(formatAmount(end.available, AmountSign.Auto)),
                    style = roles.body.copy(fontFeatureSettings = "tnum"),
                    color = if (end.available.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else colors.onSurface,
                    softWrap = false,
                    maxLines = 1,
                )
                if (after != null && after != end.available) {
                    Text(
                        withCurrencyGlyphs("\u2192 " + formatAmount(after, AmountSign.Auto)),
                        style = roles.sub.copy(fontFeatureSettings = "tnum"),
                        color = if (after.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else colors.onSurfaceVariant,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
        if (!stacked) EndAvatar(end)
        Column(Modifier.weight(1f)) {
            Text(label, style = roles.sub, color = colors.onSurfaceVariant)
            Text(
                end?.name ?: "Выберите",
                style = roles.row,
                color = if (end == null) colors.primary else colors.onSurface,
                maxLines = if (stacked) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (stacked) figures(Alignment.Start)
        }
        if (!stacked) figures(Alignment.End)
        MtIcon("chevron_right", size = 20.dp, tint = chevron)
    }
}

@Composable
internal fun EndAvatar(end: MoveEndUi?) {
    val envelope = end?.envelope
    if (envelope != null) {
        CategoryAvatar(envelope.visual.icon, envelope.visual.color, size = END_AVATAR, iconSize = 20.dp)
        return
    }
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    Box(
        Modifier.size(END_AVATAR).clip(MtShapes.full)
            .background(if (end == null) colors.surfaceContainerHighest else extended.budgetOkContainer),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(if (end == null) "add" else "account_balance_wallet", size = 20.dp, tint = if (end == null) colors.onSurface else extended.onBudgetOkContainer)
    }
}

/** The name of a row of «Распределить» and the caption under it; [arrow] — the name opens the card. */
@Composable
internal fun EnvelopeName(
    name: String,
    caption: String,
    over: Boolean,
    modifier: Modifier = Modifier,
    arrow: Boolean = false,
    strong: Boolean = false,
    stacked: Boolean = false,
) {
    val colors = MonetaTheme.colors
    val roles = MonetaTheme.roles
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = if (strong) roles.row.copy(fontWeight = FontWeight.SemiBold) else roles.row,
                color = colors.onSurface,
                maxLines = if (stacked) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (arrow) MtIcon("chevron_right", size = 18.dp, tint = colors.onSurfaceVariant)
        }
        Text(
            withCurrencyGlyphs(caption),
            style = roles.sub.copy(fontFeatureSettings = "tnum"),
            color = if (over) MonetaTheme.extendedColors.budgetOver else colors.onSurfaceVariant,
        )
    }
}

/** The amount field of a row of «Распределить»: no currency sign, right-aligned; the focused one shows an outline and a caret. */
@Composable
internal fun EnvelopeField(text: String, zero: Boolean, focused: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .widthIn(min = FIELD_MIN_WIDTH)
            .heightIn(min = FIELD_HEIGHT)
            .clip(MtShapes.md)
            .background(if (focused) colors.surface else colors.surfaceContainerHigh)
            .then(if (focused) Modifier.border(2.dp, colors.primary, MtShapes.md) else Modifier)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClickLabel = "Ввести сумму", role = Role.Button, onClick = onClick))
            .padding(horizontal = Spacing.space3),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MonetaTheme.roles.amount.copy(fontFeatureSettings = "tnum"),
            color = if (zero) colors.onSurfaceVariant else colors.onSurface,
            textAlign = TextAlign.End,
            softWrap = false,
            maxLines = 1,
        )
        if (focused) {
            Spacer(Modifier.width(2.dp))
            Box(Modifier.width(2.dp).height(20.dp).background(colors.primary))
        }
    }
}
