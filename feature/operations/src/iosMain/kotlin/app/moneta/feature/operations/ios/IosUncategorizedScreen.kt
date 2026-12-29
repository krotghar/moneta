package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** What the list asks of the native shell; the ids are text. */
interface IosUncategorizedNavigator {
    /** The sheet of the categories for this operation. */
    fun chooseCategory(operationId: String)

    fun openOperation(operationId: String)
}

/** The spending without a category, the newest first: a touch chooses the category, the menu of a held row opens the operation. */
class IosUncategorizedScreen(koin: Koin, private val navigator: IosUncategorizedNavigator) : IosScreen() {
    private val model: UncategorizedViewModel = keep("uncategorized", koin.get())

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        PickList(link, rows(state), "Всё разобрано")
    }

    private fun rows(state: UncategorizedUiState): List<PickItem> {
        val rows = state.days.flatMap { day -> day.rows.map { day.title.substringBefore(",") to it } }
        return rows.mapIndexed { index, (day, row) ->
            val id = row.operationId.value.toString()
            PickItem.Row(
                key = id,
                title = row.title,
                subtitle = listOf(day, row.subtitle).filter { it.isNotEmpty() }.joinToString(" · "),
                place = RowPlace.of(index, rows.size),
                symbol = "questionmark.circle.fill",
                value = formatAmount(row.amount, AmountSign.Minus),
                checkable = false,
                menu = listOf(RowAction("Изменить", "pencil") { navigator.openOperation(id) }),
            ) { navigator.chooseCategory(id) }
        }
    }
}
