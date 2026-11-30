package app.moneytracker.feature.backup.ui

import androidx.compose.runtime.Composable
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.feature.backup.ui.format.currencyLabel

@Composable
internal fun MainCurrencySheet(
    options: List<CurrencyCode>,
    onSelect: (CurrencyCode) -> Unit,
    onDismiss: () -> Unit,
) {
    OptionSheet(
        title = "Основная валюта",
        hint = "В ней считаются конверты, «Свободные» и итоги. Выбирается один раз",
        options = options.map { it to currencyLabel(it) },
        selected = null,
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}
