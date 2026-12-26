package app.moneta.feature.currency.wide

import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.model.money.CurrencyCode

/** Currencies of a wide window. Only the header so far. */
@Composable
fun CurrencySection(header: MtSectionHeaderSlot, start: CurrencyCode? = null, onStartClosed: () -> Unit = {}) {
    header {}
}
