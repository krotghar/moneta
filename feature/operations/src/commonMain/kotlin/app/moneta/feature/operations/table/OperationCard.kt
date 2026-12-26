package app.moneta.feature.operations.table

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtMoreButton
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.operation.OperationId

@Composable
internal fun OperationCard(id: OperationId, host: TableHost, base: TableBase) {
    val row = base.row(id) ?: return
    Column(Modifier.fillMaxSize()) {
        MtCardHeader(row.title, host.card::close) {
            WideIconButton("delete", "Удалить операцию", { host.delete(id) })
            MtMoreButton(listOf(FabMenuItem("Открыть форму", "edit_note") { host.openForm(id) }))
        }
        Text(withCurrencyGlyphs(row.amountText), Modifier.padding(horizontal = 16.dp), style = MonetaTheme.amountTypography.large)
    }
}
