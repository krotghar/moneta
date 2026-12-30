package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.BreakdownAlert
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
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeMove
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.MoveChipKind
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.MoveEndUi
import app.moneta.feature.budget.state.MoveSide
import app.moneta.feature.budget.state.MoveWarning
import kotlinx.datetime.plusMonth

private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 320.dp

/**
 * Move of money between envelopes of the month (8.2), «Свободные» being one of the ends. Saved only by ✓ ([onSave]);
 * the source may go below zero, the sheet warns about it.
 */
@Composable
internal fun EnvelopeMoveSheet(
    state: BudgetUiState.Ready,
    move: EnvelopeMove,
    /** Changes the move from its latest value: keys typed faster than a frame each see the previous one. */
    onMove: ((EnvelopeMove) -> EnvelopeMove) -> Unit,
    onSave: (from: MoveEnd, to: MoveEnd, amount: Money) -> Unit,
    /** The move as it is now: ✓ reads it, as the keys before ✓ may not have reached this composition. */
    latest: () -> EnvelopeMove?,
) {
    val ends = EnvelopeMover.ends(state)
    val picking = move.picking
    if (picking != null) {
        val other = if (picking == MoveSide.From) move.to else move.from
        EndPicker(
            title = if (picking == MoveSide.From) "Откуда" else "Куда",
            choices = EnvelopeMover.choices(ends, other),
            canGoBack = move.from != null || move.to != null,
            onBack = { onMove { it.copy(picking = null) } },
            onPick = { end ->
                onMove { if (picking == MoveSide.From) it.copy(from = end, picking = null) else it.copy(to = end, picking = null) }
            },
        )
        return
    }
    MoveForm(state, ends, move, onMove, onSave, latest)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoveForm(
    state: BudgetUiState.Ready,
    ends: List<MoveEndUi>,
    move: EnvelopeMove,
    onMove: ((EnvelopeMove) -> EnvelopeMove) -> Unit,
    onSave: (MoveEnd, MoveEnd, Money) -> Unit,
    latest: () -> EnvelopeMove?,
) {
    val currency = state.mainCurrency
    val digits = CurrencyMinorUnits.of(currency)
    val from = EnvelopeMover.find(ends, move.from)
    val to = EnvelopeMover.find(ends, move.to)
    val amount = EnvelopeMover.amountOf(move.text, currency)
    val colors = MonetaTheme.colors

    val details = @Composable {
        Text(
            "Перевод · ${RuDates.nominative(state.month)}",
            style = MonetaTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3),
        )
        Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            Box {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                    EndRow("Откуда", from, amount?.let { a -> from?.let { it.available - a } }) { onMove { it.copy(picking = MoveSide.From) } }
                    EndRow("Куда", to, amount?.let { a -> to?.let { EnvelopeMover.receiverAfter(it, a) } }) { onMove { it.copy(picking = MoveSide.To) } }
                }
                SwapButton(
                    enabled = !(move.from == null && move.to == null),
                    onClick = { onMove { it.copy(from = it.to, to = it.from) } },
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            AmountField(
                value = AmountExpression(move.text, digits).display(),
                currency = "${currencySymbol(currency)} ${currency.value}",
                label = "Сумма перевода",
                compact = true,
                error = move.attempted && amount == null,
                hint = "Введите сумму больше нуля".takeIf { move.attempted && amount == null },
            )
            val chips = EnvelopeMover.chips(from, to)
            if (chips.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.forEach { chip ->
                        MtFilterChip(
                            chip.label,
                            selected = false,
                            onClick = { onMove { it.copy(text = AllocateEditor.seed(chip.value, digits), fresh = true) } },
                            compact = true,
                            leadingIcon = if (chip.kind == MoveChipKind.CoverOverspending) "add" else "output",
                        )
                    }
                }
            }
        }
        when (val warning = EnvelopeMover.warning(from, amount)) {
            null -> Unit
            is MoveWarning.EnvelopeMinus -> BreakdownAlert(
                "В «${warning.name}» станет ${formatAmount(warning.after, AmountSign.Auto)}. Если не покрыть до конца " +
                    "${RuDates.genitive(state.month)}, минус спишется из Свободных ${RuDates.genitive(state.month.plusMonth())}. " +
                    "Перевести можно.",
                modifier = Modifier.padding(top = Spacing.space3).semantics { liveRegion = LiveRegionMode.Polite },
            )
            is MoveWarning.FreeMinus -> BreakdownAlert(
                "Свободных не хватает: Свободно станет ${formatAmount(warning.after, AmountSign.Auto)}. Перевести можно.",
                modifier = Modifier.padding(top = Spacing.space3).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
    val onKey = { key: KeypadKey -> onMove { it.copy(text = AllocateEditor.press(it.text, key, it.fresh, digits), fresh = false) } }
    val onDone: () -> Unit = done@{
        // Gone: the move was saved and closed, a second ✓ of the same frame must not write it again.
        val current = latest() ?: return@done
        val source = EnvelopeMover.find(ends, current.from)
        val target = EnvelopeMover.find(ends, current.to)
        val sum = EnvelopeMover.amountOf(current.text, currency)
        when {
            source == null -> onMove { it.copy(picking = MoveSide.From) }
            target == null -> onMove { it.copy(picking = MoveSide.To) }
            sum == null -> onMove { it.copy(attempted = true) }
            EnvelopeMover.canSave(source.end, target.end, sum) -> onSave(source.end, target.end, sum)
        }
    }
    val onClear = { onMove { it.copy(text = "", fresh = false) } }
    val keypad = @Composable { modifier: Modifier ->
        Keypad(
            onKey = onKey,
            onDone = onDone,
            onClear = onClear,
            doneContentDescription = "Перевести",
            modifier = modifier,
        )
    }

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
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { details() }
            keypad(Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4))
        }
    }
}

/** «Откуда» / «Куда»: the chosen end with its available amount and what it becomes, or a call to choose one. */
@Composable
private fun EndRow(label: String, end: MoveEndUi?, after: Money?, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MtShapes.md)
            .background(colors.surfaceContainerHigh)
            .clickable(onClickLabel = "Выбрать: $label", onClick = onClick)
            .padding(horizontal = Spacing.space3, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EndAvatar(end)
        Column(Modifier.weight(1f)) {
            Text(label, style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(
                end?.name ?: "Выберите",
                style = MonetaTheme.typography.bodyLarge,
                color = if (end == null) colors.primary else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (end != null) {
            Column(horizontalAlignment = Alignment.End) {
                AmountText(end.available)
                if (after != null && after != end.available) {
                    Text(
                        withCurrencyGlyphs("→ " + formatAmount(after, AmountSign.Auto)),
                        style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = if (after.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else colors.onSurfaceVariant,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }
        }
        MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun SwapButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(40.dp)) {
        Box(
            Modifier.size(32.dp).clip(MtShapes.full).background(colors.surfaceContainerLow)
                .border(1.dp, colors.outlineVariant, MtShapes.full),
            contentAlignment = Alignment.Center,
        ) {
            MtIcon("swap_vert", size = 18.dp, tint = colors.onSurface, contentDescription = "Поменять местами")
        }
    }
}

@Composable
private fun EndAvatar(end: MoveEndUi?) {
    val envelope = end?.envelope
    if (envelope != null) {
        CategoryAvatar(envelope.visual.icon, envelope.visual.color, size = 36.dp, iconSize = 20.dp)
    } else {
        val colors = MonetaTheme.colors
        Box(
            Modifier.size(36.dp).clip(MtShapes.full)
                .background(if (end == null) colors.surfaceContainerHighest else MonetaTheme.extendedColors.budgetOkContainer),
            contentAlignment = Alignment.Center,
        ) {
            MtIcon(if (end == null) "add" else "account_balance_wallet", size = 20.dp, tint = colors.onSurface)
        }
    }
}

@Composable
private fun AmountText(amount: Money) {
    Text(
        withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
        style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        color = if (amount.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else MonetaTheme.colors.onSurface,
        softWrap = false,
        maxLines = 1,
    )
}

/** Choice of one end: «Свободные» first, then the envelopes in the order of the month's list. */
@Composable
private fun EndPicker(title: String, choices: List<MoveEndUi>, canGoBack: Boolean, onBack: () -> Unit, onPick: (MoveEnd) -> Unit) {
    val colors = MonetaTheme.colors
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = canGoBack,
        onBackCompleted = onBack,
    )
    BreakdownSheet {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space1, end = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canGoBack) {
                IconButton(onClick = onBack) { MtIcon("arrow_back", tint = colors.onSurface, contentDescription = "Назад") }
            } else {
                Box(Modifier.width(Spacing.space3))
            }
            Text(title, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(choices, key = { it.end.toString() }) { choice ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = "Выбрать", onClick = { onPick(choice.end) })
                        .padding(horizontal = Spacing.space4, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EndAvatar(choice)
                    Column(Modifier.weight(1f)) {
                        Text(choice.name, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        choice.caption?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1) }
                    }
                    AmountText(choice.available)
                }
            }
        }
    }
}
