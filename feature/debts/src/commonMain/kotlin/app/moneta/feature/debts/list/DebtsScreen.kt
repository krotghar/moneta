package app.moneta.feature.debts.list

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFab
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtListDetailPlaceholder
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.navigation.DebtEntryRoute
import app.moneta.core.navigation.DebtPersonRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.debts.DebtPersonRow
import app.moneta.feature.debts.HeaderIconButton
import app.moneta.feature.debts.InfoPlate
import app.moneta.feature.debts.logic.DebtGroupUi
import app.moneta.feature.debts.logic.DebtRowUi
import app.moneta.feature.debts.person.DebtPersonCard
import org.koin.compose.viewmodel.koinViewModel

internal const val NEW_DEBT_DESCRIPTION = "Новая долговая операция"
internal const val HELP_TEXT = "Сальдо — сумма долговых операций с человеком: дал, взял, вернули. Долг в другой валюте показывается в ней."

@Composable
fun DebtsScreen(navigator: Navigator) = DebtsScreen(navigator, initialPerson = null)

/** [initialPerson] seeds the card of a wide window for previews. */
@Composable
internal fun DebtsScreen(navigator: Navigator, initialPerson: String?) {
    val viewModel = koinViewModel<DebtsViewModel>()
    val state by viewModel.state.collectAsState()
    val wide = isWideLayout()
    // The person shown at the right of a wide window; on a narrow one a person opens as a screen of its own.
    val card = rememberMtCardState(SelectedPersonSaver, initialPerson)
    MtCardLayout(
        state = card,
        main = {
            DebtsPane(
                state = state,
                wide = wide,
                selected = card.shown,
                onBack = navigator::navigateBack,
                onOpen = { id -> if (wide) card.show(id) else navigator.navigateTo(DebtPersonRoute(id)) },
                onAdd = { navigator.navigateTo(DebtEntryRoute()) },
            )
        },
        card = { payeeId ->
            DebtPersonCard(
                payeeId,
                onClose = card::close,
                // A deleted person: the card goes without asking.
                onGone = { card.replace(null) },
                onDebt = { kind -> navigator.navigateTo(DebtEntryRoute(payeeId, kind)) },
                onOpenOperation = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
            )
        },
        empty = { MtListDetailPlaceholder("Выберите человека, чтобы увидеть долговые операции с ним", icon = "handshake") },
        modifier = Modifier.background(MonetaTheme.colors.surface),
    )
}

private val SelectedPersonSaver = Saver<String?, String>(save = { it.orEmpty() }, restore = { it.ifEmpty { null } })

@Composable
private fun DebtsPane(
    state: DebtsUiState,
    wide: Boolean,
    selected: String?,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                HeaderIconButton("arrow_back", "Назад", onBack)
                Text("Долги", style = MonetaTheme.typography.titleLarge, color = MonetaTheme.colors.onSurface, modifier = Modifier.weight(1f))
            }
            when (state) {
                DebtsUiState.Loading -> Unit
                is DebtsUiState.Content ->
                    if (state.hasDebts) {
                        DebtsList(state, selected, wide, onOpen = { onOpen(it.value.toString()) })
                    } else {
                        EmptyDebts(onAdd = onAdd)
                    }
            }
        }
        if ((state as? DebtsUiState.Content)?.hasDebts == true) {
            MtFab(
                onClick = onAdd,
                contentDescription = NEW_DEBT_DESCRIPTION,
                modifier = Modifier.align(Alignment.BottomEnd).padding(Spacing.space4),
            )
        }
    }
}

@Composable
private fun EmptyDebts(onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(Spacing.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterVertically),
    ) {
        MtIcon("handshake", size = 48.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        Text("Долгов нет", style = MonetaTheme.typography.titleMedium, color = MonetaTheme.colors.onSurface)
        Text(
            "Когда дадите или возьмёте в долг, здесь появится человек и сальдо.",
            style = MonetaTheme.typography.bodyMedium,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
        MtButton("Записать долг", onAdd, icon = "add")
    }
}

@Composable
private fun DebtsList(state: DebtsUiState.Content, selected: String?, wide: Boolean, onOpen: (PayeeId) -> Unit) {
    val content = state.content
    var settledExpanded by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.space4),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            ) {
                Tile(Words.OWED_TO_ME, content.owedToMe.total, Modifier.weight(1f))
                Tile(Words.I_OWE, content.iOwe.total, Modifier.weight(1f))
            }
        }
        group(content.owedToMe, Words.OWED_TO_ME, selected, wide, onOpen)
        group(content.iOwe, Words.I_OWE, selected, wide, onOpen)
        if (content.missingRates.isNotEmpty()) {
            item {
                val codes = content.missingRates.joinToString(", ") { it.value }
                Text(
                    "Нет курса $codes — сумма не вошла в итог",
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.extendedColors.budgetWarn,
                    modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
                )
            }
        }
        if (content.settled.isNotEmpty()) {
            item {
                MtButton(
                    "Рассчитались · ${content.settled.size}",
                    { settledExpanded = !settledExpanded },
                    modifier = Modifier.padding(horizontal = Spacing.space2, vertical = Spacing.space2),
                    variant = ButtonVariant.Text,
                    icon = "done_all",
                )
            }
            if (settledExpanded) rows(content.settled, selected, wide, onOpen)
        }
        item { InfoPlate(HELP_TEXT, Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space4)) }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

private fun LazyListScope.group(group: DebtGroupUi, title: String, selected: String?, wide: Boolean, onOpen: (PayeeId) -> Unit) {
    if (group.rows.isEmpty()) return
    item { ListHeader(title = title, trailing = formatAmount(group.total, AmountSign.None)) }
    rows(group.rows, selected, wide, onOpen)
}

/** On a wide window the rows are a choice of the detail column ([selected] — the open person); on a narrow one — links. */
private fun LazyListScope.rows(rows: List<DebtRowUi>, selected: String?, wide: Boolean, onOpen: (PayeeId) -> Unit) {
    items(rows, key = { it.payeeId.value.toString() + (it.amount?.currency?.value ?: "") }) { row ->
        DebtPersonRow(row, onClick = { onOpen(row.payeeId) }, selected = if (wide) row.payeeId.value.toString() == selected else null)
    }
}

@Composable
private fun Tile(title: String, total: Money, modifier: Modifier) {
    val colors = MonetaTheme.colors
    Column(
        modifier.clip(MtShapes.lg).background(colors.surfaceContainerLow).padding(Spacing.space3),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Text(title, style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Text(
            withCurrencyGlyphs(formatAmount(total, AmountSign.None)),
            style = MonetaTheme.amountTypography.medium,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}
