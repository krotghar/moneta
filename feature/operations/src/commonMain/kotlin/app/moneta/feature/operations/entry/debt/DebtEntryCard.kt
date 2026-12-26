package app.moneta.feature.operations.entry.debt

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.MtCardHeader

@Composable
fun DebtEntryCard(payeeId: String?, kind: String?, onClose: () -> Unit, onSaved: (payeeId: String?) -> Unit) {
    Column {
        MtCardHeader("Долг", onClose)
        Text("…")
    }
}
