package app.moneytracker.feature.operations.stub

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun OperationsStubScreen(
    title: String,
    details: String,
    actions: List<Pair<String, () -> Unit>>,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(title)
        Text(details)
        actions.forEach { (label, action) ->
            Button(onClick = action) { Text(label) }
        }
        Button(onClick = onBack) { Text("Назад") }
    }
}
