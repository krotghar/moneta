package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeUIViewController
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** The spending without a category, by day: a touch opens the operation. */
@OptIn(ExperimentalComposeUiApi::class)
class IosUncategorizedScreen(koin: Koin, private val open: (IosEntryTarget) -> Unit) {
    private val model: UncategorizedViewModel = koin.get()

    val link = ScrollLink()

    val controller: UIViewController = ComposeUIViewController(configure = { opaque = false }) {
        val state by model.state.collectAsState()
        IosTheme { PickList(link, rows(state), "Всё разобрано") }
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
