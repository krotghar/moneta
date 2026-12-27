package app.moneta.feature.currency.history

import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Snackbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.designsystem.component.DialogSystemBars
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.MtFieldEscape
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.RateSource
import app.moneta.feature.currency.ui.CurrencyTopBar
import app.moneta.feature.currency.ui.formatDate
import app.moneta.feature.currency.ui.formatRate
import app.moneta.feature.currency.ui.formatRateInput
import app.moneta.feature.currency.ui.historyNoticeText
import app.moneta.feature.currency.ui.manualRateErrorText
import app.moneta.feature.currency.ui.sourceLabel
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun CurrencyHistoryScreen(
    currency: CurrencyCode,
    onBack: () -> Unit,
    viewModel: CurrencyHistoryViewModel = koinViewModel(key = currency.value) { parametersOf(currency) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CurrencyHistoryContent(
        state = state,
        onBack = onBack,
        onSave = viewModel::setManualRate,
        onClear = viewModel::clearManualRate,
        onDismissNotice = viewModel::dismissNotice,
    )
}

/**
 * Rate of one currency to AMD: the current rate on top, the last year below. The button or a day opens the
 * manual edit sheet; [onSave] returns the validation error or `null` when the rate is accepted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CurrencyHistoryContent(
    state: CurrencyHistoryState,
    onBack: () -> Unit,
    onSave: (LocalDate, String) -> ManualRateError?,
    onClear: (LocalDate) -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    var editDateIso by rememberSaveable { mutableStateOf<String?>(null) }
    val editDate = editDateIso?.let(LocalDate::parse)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val closeSheet: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { editDateIso = null }
    }
    val snackbar = remember { SnackbarHostState() }
    val notice = state.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(historyNoticeText(notice))
            onDismissNotice()
        }
    }
    val current = state.rates.firstOrNull()
    Box(modifier.fillMaxSize().background(colors.surface)) {
        Column(Modifier.fillMaxSize()) {
            CurrencyTopBar("${state.currency.value} — курс к драму", onBack)
            LazyColumn(Modifier.weight(1f)) {
                item { CurrentRateCard(state, current) }
                item { ListHeader("За год") }
                if (state.rates.isEmpty()) {
                    item {
                        Text(
                            "История появится после первой загрузки курсов",
                            style = MonetaTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
                        )
                    }
                }
                items(state.rates, key = { it.id.value.toString() }) { rate ->
                    HistoryRow(rate, state.today, onClick = { editDateIso = rate.date.toString() })
                }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
        MtExtendedFab(
            "Задать курс",
            { editDateIso = state.today.toString() },
            Modifier.align(Alignment.BottomEnd).padding(16.dp),
            icon = "edit",
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4)) { data ->
            Snackbar(
                data,
                containerColor = colors.inverseSurface,
                contentColor = colors.inverseOnSurface,
                shape = MtShapes.xs,
            )
        }
    }
    if (editDate != null) {
        ModalBottomSheet(
            onDismissRequest = { editDateIso = null },
            sheetState = sheetState,
            shape = MtShapes.sheet,
            containerColor = colors.surfaceContainerLow,
            scrimColor = colors.scrim,
        ) {
            DialogSystemBars()
            MtFieldEscape { escape ->
                Column(escape) {
                    ManualRateSheetBody(
                        currency = state.currency,
                        date = editDate,
                        today = state.today,
                        existing = state.rates.firstOrNull { it.date == editDate },
                        onSave = { input -> onSave(editDate, input).also { if (it == null) closeSheet() } },
                        onClear = {
                            onClear(editDate)
                            closeSheet()
                        },
                        onCancel = closeSheet,
                    )
                }
            }
        }
    }
}

@Composable
private fun CurrentRateCard(state: CurrencyHistoryState, current: ExchangeRate?) {
    val colors = MonetaTheme.colors
    val symbol = currencySymbol(state.currency)
    Column(
        Modifier
            .padding(horizontal = Spacing.space4)
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .background(colors.surfaceContainerLow)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Text("Курс за 1 $symbol", style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Text(
            withCurrencyGlyphs(if (current == null) "—" else "${formatRate(current.rate)} ֏"),
            style = MonetaTheme.amountTypography.large,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            if (current == null) "Курс ещё не загружен" else "${formatDate(current.date, state.today)} · ${sourceLabel(current.source)}",
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun HistoryRow(rate: ExchangeRate, today: LocalDate, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(formatDate(rate.date, today), style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                if (rate.source == RateSource.MANUAL) MtIcon(MtIcons.MANUAL, size = 14.dp, tint = colors.onSurfaceVariant)
                Text(sourceLabel(rate.source), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Text(
            withCurrencyGlyphs("${formatRate(rate.rate)} ֏"),
            style = MonetaTheme.amountTypography.medium,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ManualRateSheetBody(
    currency: CurrencyCode,
    date: LocalDate,
    today: LocalDate,
    existing: ExchangeRate?,
    onSave: (String) -> ManualRateError?,
    onClear: () -> Unit,
    onCancel: () -> Unit,
) {
    var input by rememberSaveable(date.toString()) { mutableStateOf(existing?.let { formatRateInput(it.rate) } ?: "") }
    var errorName by rememberSaveable(date.toString()) { mutableStateOf<String?>(null) }
    ManualRateForm(
        currency = currency,
        title = "Курс на ${formatDate(date, today)}",
        input = input,
        error = errorName?.let(ManualRateError::valueOf),
        canClear = existing?.source == RateSource.MANUAL,
        onInput = {
            input = it
            errorName = null
        },
        onSave = { errorName = onSave(input)?.name },
        onClear = onClear,
        onCancel = onCancel,
    )
}

/** Body of the manual edit sheet; separate from the sheet so that it can be rendered on its own. */
@Composable
internal fun ManualRateForm(
    currency: CurrencyCode,
    title: String,
    input: String,
    error: ManualRateError?,
    canClear: Boolean,
    onInput: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    Column(
        modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space6),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        Text(title, style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
        Text(
            withCurrencyGlyphs(
                "Сколько драмов за 1 ${currencySymbol(currency)}. Загрузка курсов ручной курс не перезапишет.",
            ),
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        TextInputField(
            icon = MtIcons.MANUAL,
            value = input,
            onValueChange = onInput,
            placeholder = "Курс, например 400,12",
            isError = error != null,
        )
        if (error != null) {
            Text(
                manualRateErrorText(error),
                style = MonetaTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (canClear) {
            MtButton("Вернуть официальный курс", onClick = onClear, variant = ButtonVariant.Text, icon = "history")
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtButton("Отмена", onClick = onCancel, variant = ButtonVariant.Text)
            MtButton("Сохранить", onClick = onSave)
        }
    }
}
