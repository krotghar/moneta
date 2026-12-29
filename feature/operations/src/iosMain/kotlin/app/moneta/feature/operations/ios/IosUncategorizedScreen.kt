package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** The spending without a category, by day: a touch opens the operation. */
class IosUncategorizedScreen(koin: Koin, private val open: (IosEntryTarget) -> Unit) : IosScreen() {
    private val model: UncategorizedViewModel = keep("uncategorized", koin.get())

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        PickList(link, rows(state), "Всё разобрано")
    }

    private fun rows(state: UncategorizedUiState): List<PickItem> = state.days.flatMap { day ->
        listOf(PickItem.Header(day.title, day.title)) + day.rows.mapIndexed { index, row ->
            val id = row.operationId.value.toString()
            PickItem.Row(
                key = id,
                title = row.title,
                subtitle = row.subtitle,
                place = RowPlace.of(index, day.rows.size),
                symbol = "questionmark.circle.fill",
                value = formatAmount(row.amount, AmountSign.Minus),
                checkable = false,
            ) { open(IosEntryTarget.Edit(id)) }
        }
    }
}
