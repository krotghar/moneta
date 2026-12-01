package app.moneytracker.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.AmountField
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.ChipRow
import app.moneytracker.core.designsystem.component.Keypad
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money
import app.moneytracker.feature.budget.state.BudgetUiState
import app.moneytracker.feature.budget.state.EnvelopeUi

private enum class Side { From, To }

/**
 * «Деньги в конверт»: from the free money or another envelope into an envelope, or back to the free money.
 * Saves only on ✓; nothing is moved by itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoveMoneyScreen(
    state: BudgetUiState.Ready,
    request: MoveRequest,
    saving: Boolean,
    onClose: () -> Unit,
    onAssign: (CategoryId, Money) -> Unit,
    onMove: (CategoryId, CategoryId, Money) -> Unit,
    onReturn: (CategoryId, Money) -> Unit,
) {
    val main = state.mainCurrency
    val digits = CurrencyMinorUnits.of(main)
    val envelopes = state.envelopes
    var from by rememberSaveable(request, saver = EndpointStateSaver) { mutableStateOf(request.from) }
    var to by rememberSaveable(request, saver = EndpointStateSaver) { mutableStateOf(request.to) }
    var typed by rememberSaveable(request) {
        mutableStateOf(request.amountMinor?.let { AmountExpression.of(it, digits).text } ?: "")
    }
    val expression = AmountExpression(typed, digits)
    // The amount is shown as wrong only after ✓, not while it is still being typed («5+», «0,»).
    var attempted by rememberSaveable(request) { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Side?>(null) }

    fun envelopeOf(endpoint: Endpoint?): EnvelopeUi? =
        (endpoint as? Endpoint.Envelope)?.let { e -> envelopes.firstOrNull { it.categoryId == e.categoryId } }
    fun availableOf(endpoint: Endpoint?): Money? = when (endpoint) {
        Endpoint.Free -> state.free?.total
        is Endpoint.Envelope -> envelopeOf(endpoint)?.available?.total
        null -> null
    }
    fun nameOf(endpoint: Endpoint?): String? = when (endpoint) {
        Endpoint.Free -> "Свободные"
        is Endpoint.Envelope -> envelopeOf(endpoint)?.name ?: state.names.categories[endpoint.categoryId]
        null -> null
    }

    val amountMinor = expression.valueMinor()
    val source = from
    val target = to
    val valid = amountMinor != null && amountMinor > 0 && source != null && target != null && source != target &&
        !(source is Endpoint.Free && target is Endpoint.Free)

    fun submit() {
        if (saving) return
        if (!valid) {
            attempted = true
            return
        }
        val amount = Money(amountMinor, main)
        when {
            source is Endpoint.Free && target is Endpoint.Envelope -> onAssign(target.categoryId, amount)
            source is Endpoint.Envelope && target is Endpoint.Envelope -> onMove(source.categoryId, target.categoryId, amount)
            source is Endpoint.Envelope && target is Endpoint.Free -> onReturn(source.categoryId, amount)
        }
    }

    Column(Modifier.fillMaxSize().background(MoneyTrackerTheme.colors.surface)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1, end = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        ) {
            IconButton(onClick = onClose) { MtIcon("close", tint = MoneyTrackerTheme.colors.onSurface, contentDescription = "Закрыть") }
            Text(
                if (target is Endpoint.Free) "Деньги в Свободные" else "Деньги в конверт",
                style = MoneyTrackerTheme.typography.titleLarge,
                color = MoneyTrackerTheme.colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            MtFilterChip(RuDates.nominative(state.month).replaceFirstChar { it.uppercaseChar() }, selected = false, onClick = {})
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            MtSegmentedButton(
                options = listOf("Из Свободных", "Из конверта"),
                selectedIndex = if (source is Endpoint.Free) 0 else 1,
                onSelect = { index ->
                    if (index == 0) {
                        from = Endpoint.Free
                        if (to is Endpoint.Free) to = null
                    } else if (from is Endpoint.Free || from == null) {
                        from = null
                        picking = Side.From
                    }
                },
            )
            Column(Modifier.fillMaxWidth().clip(MtShapes.lg).background(MoneyTrackerTheme.colors.surfaceContainerLow)) {
                EndpointRow(
                    label = "Откуда",
                    endpoint = source,
                    envelope = envelopeOf(source),
                    name = nameOf(source),
                    available = availableOf(source),
                    onClick = if (source is Endpoint.Free) null else ({ picking = Side.From }),
                )
                Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.space4).height(1.dp).background(MoneyTrackerTheme.colors.outlineVariant))
                EndpointRow(
                    label = "Куда",
                    endpoint = target,
                    envelope = envelopeOf(target),
                    name = nameOf(target),
                    available = availableOf(target),
                    onClick = { picking = Side.To },
                )
            }
            AmountField(
                value = expression.display(),
                currency = "${currencySymbol(main)} ${main.value}",
                label = "Сумма",
                labelEnd = "основная валюта",
                focused = true,
                error = attempted && (amountMinor == null || amountMinor <= 0),
                hint = when {
                    !attempted -> null
                    amountMinor == null -> "Допишите сумму"
                    amountMinor <= 0 -> "Сумма должна быть больше нуля"
                    source == null || target == null -> "Выберите, откуда и куда"
                    else -> null
                },
            )
            QuickAmounts(
                targetAvailable = availableOf(target),
                source = source,
                sourceName = nameOf(source),
                sourceAvailable = availableOf(source),
                currentMinor = amountMinor,
                onPick = { typed = AmountExpression.of(it, digits).text },
            )
            if (amountMinor != null && amountMinor > 0 && source != null && target != null) {
                val amount = Money(amountMinor, main)
                val after = listOfNotNull(
                    availableOf(source)?.let { "${nameOf(source)} ${formatAmount(it - amount, AmountSign.Auto)}" },
                    availableOf(target)?.let { "${nameOf(target)} ${formatAmount(it + amount, AmountSign.Auto)}" },
                )
                if (after.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                        MtIcon("east", size = 18.dp, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
                        Text(
                            withCurrencyGlyphs("После: " + after.joinToString(" · ")),
                            style = MoneyTrackerTheme.typography.bodySmall,
                            color = MoneyTrackerTheme.colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(MtShapes.sheet)
                .background(MoneyTrackerTheme.colors.surfaceContainerLow)
                .padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space2, bottom = Spacing.space4),
        ) {
            Keypad(
                onKey = {
                    typed = expression.press(it).text
                    attempted = false
                },
                onDone = ::submit,
                onClear = { typed = "" },
                doneContentDescription = if (target is Endpoint.Free) "Забрать" else "Перекинуть",
            )
        }
    }

    val side = picking
    if (side != null) {
        ModalBottomSheet(
            onDismissRequest = { picking = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MoneyTrackerTheme.colors.surfaceContainerLow,
            scrimColor = MoneyTrackerTheme.colors.scrim,
            shape = MtShapes.sheet,
        ) {
            val other = if (side == Side.From) target else source
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Spacing.space4)) {
                Text(
                    if (side == Side.From) "Откуда взять" else "Куда положить",
                    style = MoneyTrackerTheme.typography.titleMedium,
                    color = MoneyTrackerTheme.colors.onSurface,
                    modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
                )
                if (side == Side.To && source !is Endpoint.Free) {
                    EndpointRow(null, Endpoint.Free, null, "Свободные", state.free?.total, onClick = {
                        to = Endpoint.Free
                        picking = null
                    })
                }
                envelopes.filter { other !is Endpoint.Envelope || it.categoryId != other.categoryId }.forEach { envelope ->
                    val endpoint = Endpoint.Envelope(envelope.categoryId)
                    EndpointRow(null, endpoint, envelope, envelope.name, envelope.available?.total, onClick = {
                        if (side == Side.From) from = endpoint else to = endpoint
                        picking = null
                    })
                }
            }
        }
    }
}

@Composable
private fun EndpointRow(
    label: String?,
    endpoint: Endpoint?,
    envelope: EnvelopeUi?,
    name: String?,
    available: Money?,
    onClick: (() -> Unit)?,
) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            endpoint is Endpoint.Free -> Box(
                Modifier.size(32.dp).clip(MtShapes.full).background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { MtIcon("account_balance_wallet", size = 18.dp, tint = colors.onPrimaryContainer) }
            envelope != null -> CategoryAvatar(categoryIcon(envelope.icon), categoryColor(envelope.color, envelope.categoryId), size = 32.dp, iconSize = 18.dp)
            else -> Box(
                Modifier.size(32.dp).clip(MtShapes.full).background(colors.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { MtIcon("add", size = 18.dp, tint = colors.onSurfaceVariant) }
        }
        Column(Modifier.weight(1f)) {
            if (label != null) Text(label, style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(
                name ?: "Выберите конверт",
                style = MoneyTrackerTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (name != null) colors.onSurface else colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (available != null) {
            Text(
                withCurrencyGlyphs(formatAmount(available, AmountSign.Auto)),
                style = MoneyTrackerTheme.amountTypography.medium.copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    available.amountMinor < 0 -> extended.budgetOver
                    available.amountMinor == 0L -> colors.onSurfaceVariant
                    endpoint is Endpoint.Free -> colors.onSurface
                    else -> extended.budgetOk
                },
                softWrap = false,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuickAmounts(
    targetAvailable: Money?,
    source: Endpoint?,
    sourceName: String?,
    sourceAvailable: Money?,
    currentMinor: Long?,
    onPick: (Long) -> Unit,
) {
    val deficit = targetAvailable?.amountMinor?.takeIf { it < 0 }?.let { -it }
    val all = sourceAvailable?.amountMinor?.takeIf { it > 0 }
    if (deficit == null && all == null) return
    ChipRow {
        if (deficit != null) {
            MtFilterChip(
                label = "Покрыть перерасход · ${chipAmount(Money(deficit, targetAvailable.currency))}",
                selected = currentMinor == deficit,
                onClick = { onPick(deficit) },
                leadingIcon = if (currentMinor == deficit) "check" else null,
            )
        }
        if (all != null) {
            val label = if (source is Endpoint.Free) "Все Свободные" else "Всё из «$sourceName»"
            MtFilterChip(
                label = "$label · ${chipAmount(sourceAvailable)}",
                selected = currentMinor == all,
                onClick = { onPick(all) },
                leadingIcon = if (currentMinor == all) "check" else null,
            )
        }
    }
}

/** Amount for a chip label: a no-break space between thousands, the thin pair is hardly visible in a chip. */
private fun chipAmount(money: Money): String = formatAmount(money, AmountSign.None).replace("\u2009\u2060", "\u00A0")
