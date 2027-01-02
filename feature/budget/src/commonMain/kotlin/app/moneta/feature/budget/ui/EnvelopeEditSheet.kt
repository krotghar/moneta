package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.component.LocalAmountFieldColor
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.component.keypadHardwareKeys
import app.moneta.core.designsystem.component.rememberKeypadFocus
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.EditChipKind
import app.moneta.feature.budget.state.EnvelopeEditFigures
import app.moneta.feature.budget.state.EnvelopeEditor
import app.moneta.feature.budget.state.EnvelopeUi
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
    amountLabel: String,
    free: Money,
    lastMonth: LastMonth,
    edit: EnvelopeEdit,
    /** Changes the edit from its latest value: keys typed faster than a frame each see the previous one. */
    onEdit: ((EnvelopeEdit) -> EnvelopeEdit) -> Unit,
    /** Opens the card of the envelope; `null` — the card is already under this sheet. */
    onOpenBreakdown: (() -> Unit)?,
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
    val previousMonth = month.minusMonth()

    val stacked = LocalDensity.current.fontScale >= 1.5f

    val details = @Composable {
        Text(
            amountTitle(envelope.name, month),
            style = MonetaTheme.roles.nav,
            color = colors.onSurface,
            maxLines = if (stacked) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3),
        )
        Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            CompositionLocalProvider(LocalAmountFieldColor provides colors.surfaceContainerHigh) {
                AmountField(
                    value = AmountExpression(edit.text, digits).display(),
                    currency = "${currencySymbol(currency)} ${currency.value}",
                    label = amountLabel,
                    labelEnd = wasText(figures.was).takeUnless { stacked },
                    compact = true,
                    labelContent = if (!stacked) null else {
                        {
                            Column {
                                listOf(amountLabel, wasText(figures.was)).forEach {
                                    Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    },
                )
            }
            val chips = EnvelopeEditor.chips(figures, previousMonth, valueMinor)
            if (chips.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                    chips.forEach { chip ->
                        MtFilterChip(
                            chip.label,
                            selected = false,
                            onClick = { onEdit { it.copy(text = AllocateEditor.seed(chip.value, digits), fresh = true) } },
                            leadingIcon = "undo".takeIf { chip.kind == EditChipKind.AsWas },
                        )
                    }
                }
            }
            val plate = freePlate(EnvelopeEditor.freeEffect(figures, newMinor))
            FreePlateContent(
                plate,
                Modifier
                    .fillMaxWidth()
                    .clip(MtShapes.md)
                    .background(if (plate.short) colors.errorContainer else colors.surfaceContainerHigh)
                    .padding(horizontal = Spacing.space3, vertical = 10.dp),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = Spacing.space2)
                .then(
                    if (onOpenBreakdown == null) {
                        Modifier
                    } else {
                        Modifier.clickable(onClickLabel = "Открыть расшифровку конверта", onClick = onOpenBreakdown)
                    },
                )
                .padding(horizontal = Spacing.space4, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                MtIcon("account_balance_wallet", size = 20.dp, tint = colors.onSurfaceVariant)
            }
            AvailableAfterContent(
                formula = EnvelopeEditor.formula(figures, newMinor, previousMonth),
                amount = EnvelopeEditor.availableAfter(figures, newMinor),
                chevron = colors.onSurfaceVariant.takeIf { onOpenBreakdown != null },
                modifier = Modifier.weight(1f),
                stacked = LocalDensity.current.fontScale >= 1.5f,
            )
        }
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
