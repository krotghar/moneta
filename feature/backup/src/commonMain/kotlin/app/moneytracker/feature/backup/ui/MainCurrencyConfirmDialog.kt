package app.moneytracker.feature.backup.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.feature.backup.ui.format.currencyLabel

@Composable
internal fun MainCurrencyConfirmDialog(
    currency: CurrencyCode,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { MtIcon("currency_exchange") },
        title = { Text(withCurrencyGlyphs("Основная валюта — ${currencyLabel(currency).replace(' ', '\u00A0')}?")) },
        text = { Text("Основную валюту потом нельзя будет поменять.") },
        confirmButton = { MtButton("Выбрать", onConfirm, variant = ButtonVariant.Text) },
        dismissButton = { MtButton("Отмена", onCancel, variant = ButtonVariant.Text) },
    )
}
