package app.moneta.feature.operations.uncategorized

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.OperationRow
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.model.operation.OperationId
import org.koin.compose.viewmodel.koinViewModel

/** «Разнести»: the badge of a feed row whose spending waits for a category. */
internal const val TODO_BADGE = "разнести"

@Composable
internal fun UncategorizedDestination(navigator: Navigator) {
    val viewModel = koinViewModel<UncategorizedViewModel>()
    val state by viewModel.state.collectAsState()
    UncategorizedScreen(
        state = state,
        onBack = navigator::navigateBack,
        onOpen = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
    )
}

/** The list to sort out: a tap opens the operation, where its category is chosen; a sorted one leaves the list. */
@Composable
private fun UncategorizedScreen(state: UncategorizedUiState, onBack: () -> Unit, onOpen: (OperationId) -> Unit) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1, end = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        ) {
            IconButton(onClick = onBack) { MtIcon("arrow_back", tint = colors.onSurface, contentDescription = "Назад") }
            Text(
                if (state.count > 0) countLabel(Words.NO_CATEGORY, state.count) else Words.NO_CATEGORY,
                style = MonetaTheme.typography.titleLarge,
                color = colors.onSurface,
            )
        }
        val total = state.total
        if (total == null) {
            Box(Modifier.fillMaxSize().padding(Spacing.space6), contentAlignment = Alignment.Center) {
                Text(
                    "Всё разобрано: у каждой траты есть конверт.",
                    style = MonetaTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.space6)) {
            item(key = "hint") {
                Text(
                    withCurrencyGlyphs(
                        "${formatAmount(total, AmountSign.None)} списано мимо конвертов. Выберите категорию — трата уйдёт в свой конверт.",
                    ),
                    style = MonetaTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
                )
            }
            state.days.forEach { day ->
                item(key = "day-${day.title}") { ListHeader(title = day.title) }
                items(day.rows, key = { "op-${it.operationId.value}" }) { row ->
                    OperationRow(
                        title = row.title,
                        subtitle = row.subtitle,
                        avatar = OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite),
                        amount = row.amount,
                        amountKind = AmountKind.Expense,
                        onClick = { onOpen(row.operationId) },
                        todo = TODO_BADGE,
                    )
                }
            }
        }
    }
}
