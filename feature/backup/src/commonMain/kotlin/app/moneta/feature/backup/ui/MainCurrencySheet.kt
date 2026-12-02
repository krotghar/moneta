package app.moneta.feature.backup.ui

import androidx.compose.runtime.Composable
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.backup.ui.format.currencyLabel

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
