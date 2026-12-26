package app.moneta.feature.debts.person

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.model.operation.OperationId

@Composable
fun DebtPersonCard(
    payeeId: String,
    onClose: () -> Unit,
    onGone: () -> Unit,
    onDebt: (kind: String) -> Unit,
    onOpenOperation: (OperationId) -> Unit,
) {
    Column {
        MtCardHeader("Человек", onClose)
        Text("…")
    }
}
