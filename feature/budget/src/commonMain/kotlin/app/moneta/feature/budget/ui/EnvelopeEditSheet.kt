package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.component.keypadHardwareKeys
import app.moneta.core.designsystem.component.rememberKeypadFocus
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.EditChipKind
import app.moneta.feature.budget.state.EnvelopeEditFigures
import app.moneta.feature.budget.state.EnvelopeEditor
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.FreeEffect
import app.moneta.feature.budget.state.LastMonth
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

/** The open amount edit sheet: the envelope of [month] and what is typed; [fresh] — the next digit replaces the seeded amount. */
internal data class EnvelopeEdit(val categoryId: CategoryId, val month: YearMonth, val text: String, val fresh: Boolean = true)

private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 320.dp

/**
 * Edit of the amount allocated to one envelope in [month] (2.18): the difference goes from or to «Свободные».
 * Saved only by ✓ ([onSave]); the plate under the chips and «Доступно после правки» follow the typed amount.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnvelopeEditSheet(
    envelope: EnvelopeUi,
    month: YearMonth,
    free: Money,
    lastMonth: LastMonth,
    edit: EnvelopeEdit,
    /** Changes the edit from its latest value: keys typed faster than a frame each see the previous one. */
    onEdit: ((EnvelopeEdit) -> EnvelopeEdit) -> Unit,
    onOpenBreakdown: () -> Unit,
    /** Saves the amount typed so far: worked out by the caller from the latest edit, not this composition's. */
    onSave: () -> Unit,
    childrenUncovered: Money = Money.zero(free.currency),
) {
    val currency = free.currency
    val digits = CurrencyMinorUnits.of(currency)
    val figures = EnvelopeEditFigures.of(envelope, free, lastMonth, childrenUncovered)
    val valueMinor = AllocateEditor.valueToSave(edit.text, digits)
    val newMinor = valueMinor ?: figures.was.amountMinor
    val colors = MonetaTheme.colors

    val details = @Composable {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryAvatar(envelope.visual.icon, envelope.visual.color, size = 32.dp, iconSize = 18.dp)
            Text(
                (if (envelope.role == EnvelopeRole.Pool) "${envelope.name} · свои деньги" else "${envelope.name} · ${RuDates.nominative(month)}"),
                style = MonetaTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            AmountField(
                value = AmountExpression(edit.text, digits).display(),
                currency = "${currencySymbol(currency)} ${currency.value}",
                label = "Распределено в ${RuDates.nominative(month)}",
                labelEnd = "было ${formatAmount(figures.was, AmountSign.Auto)}",
                compact = true,
            )
            val chips = EnvelopeEditor.chips(figures, month.minusMonth(), valueMinor)
            if (chips.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.forEach { chip ->
                        MtFilterChip(
                            chip.label,
                            selected = false,
                            onClick = { onEdit { it.copy(text = AllocateEditor.seed(chip.value, digits), fresh = true) } },
                            compact = true,
                            leadingIcon = chipIcon(chip.kind),
                        )
                    }
                }
            }
            FreePlate(EnvelopeEditor.freeEffect(figures, newMinor))
        }
        AvailableAfterLine(
            formula = EnvelopeEditor.formula(figures, newMinor),
            amount = EnvelopeEditor.availableAfter(figures, newMinor),
            onClick = onOpenBreakdown,
        )
    }
    val onKey = { key: KeypadKey -> onEdit { it.copy(text = AllocateEditor.press(it.text, key, it.fresh, digits), fresh = false) } }
    val onDone = onSave
    val onClear = { onEdit { it.copy(text = "", fresh = false) } }
    val keypad = @Composable { modifier: Modifier ->
        Keypad(
            onKey = onKey,
            onDone = onDone,
            onClear = onClear,
            doneContentDescription = "Сохранить сумму",
            modifier = modifier,
        )
    }

    // A phone on its side has no height for the keypad under the figures: it moves to the right, as in «Распределить».
    val window = LocalWindowInfo.current.containerSize
    val windowHeight = with(LocalDensity.current) { window.height.toDp() }
    val keys = rememberKeypadFocus()
    BreakdownSheet(Modifier.keypadHardwareKeys(keys, onKey, onDone, onClear)) {
        if (window.width > window.height && windowHeight < LANDSCAPE_MAX_HEIGHT) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { details() }
                keypad(Modifier.width(LANDSCAPE_KEYPAD_WIDTH).padding(end = Spacing.space4))
            }
        } else {
            // On a short window or with a large font the figures scroll, the keypad with ✓ stays at the bottom.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { details() }
            keypad(Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4))
        }
    }
}

private fun chipIcon(kind: EditChipKind): String? = when (kind) {
    EditChipKind.CoverOverspending, EditChipKind.CoverChildren -> "add"
    EditChipKind.LastMonth -> "history"
    EditChipKind.LastSpent -> "receipt_long"
    EditChipKind.ReturnRest, EditChipKind.CloseFreeMinus -> "output"
    EditChipKind.AsWas -> "undo"
}

@Composable
private fun FreePlate(effect: FreeEffect) {
    val colors = MonetaTheme.colors
    val short = effect is FreeEffect.Short
    val content = if (short) colors.onErrorContainer else colors.onSurface
    val (icon, title, caption) = when (effect) {
        is FreeEffect.Unchanged -> Triple("account_balance_wallet", "Сумма не менялась", "Свободно ${formatAmount(effect.before, AmountSign.Auto)}")
        is FreeEffect.Take -> Triple("input", "Из Свободных уйдёт ${formatAmount(effect.amount, AmountSign.None)}", freeChange(effect))
        is FreeEffect.Return -> Triple("output", "В Свободные вернётся ${formatAmount(effect.amount, AmountSign.None)}", freeChange(effect))
        is FreeEffect.Short -> Triple(
            MtIcons.ERROR,
            "Свободных не хватает ${formatAmount(effect.missing, AmountSign.None)}",
            "Сохранить можно — Свободно станет ${formatAmount(effect.after, AmountSign.Auto)}",
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MtShapes.md)
            .background(if (short) colors.errorContainer else colors.surfaceContainerHigh)
            .padding(horizontal = Spacing.space3, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            MtIcon(icon, size = 20.dp, tint = if (short) content else colors.onSurfaceVariant)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                withCurrencyGlyphs(title),
                style = MonetaTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
                color = content,
            )
            Text(
                withCurrencyGlyphs(caption),
                style = MonetaTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = content.copy(alpha = 0.85f),
            )
        }
    }
}

private fun freeChange(effect: FreeEffect): String =
    "Свободно: ${formatAmount(effect.before, AmountSign.Auto)} → ${formatAmount(effect.after, AmountSign.Auto)}"

@Composable
private fun AvailableAfterLine(formula: String, amount: Money, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = Spacing.space2)
            .clickable(onClickLabel = "Открыть расшифровку конверта", onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            MtIcon("account_balance_wallet", size = 20.dp, tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text("Доступно после правки", style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
            Text(formula, style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
        }
        Text(
            withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
            style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
            color = when {
                amount.amountMinor > 0 -> extended.budgetOk
                amount.amountMinor < 0 -> extended.budgetOver
                else -> colors.onSurfaceVariant
            },
            softWrap = false,
            maxLines = 1,
        )
        MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
    }
}
