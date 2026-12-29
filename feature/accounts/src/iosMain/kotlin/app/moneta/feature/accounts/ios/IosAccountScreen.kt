package app.moneta.feature.accounts.ios

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosHero
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowAvatar
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.SwipeRow
import app.moneta.core.designsystem.ios.SwipeState
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.feature.accounts.card.AccountCardUiState
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.card.CardPlan
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf

/** The state of the native bar of the card. */
data class IosAccountBar(
    val title: String,
    val archived: Boolean,
    /** Such an account cannot be deleted, only hidden. */
    val hasOperations: Boolean,
    /** An account outside the budget: «+» is a transfer to it. */
    val takesTransfers: Boolean,
)

/** What the card asks of the native shell. The ids are UUID strings, the dates ISO. */
interface IosAccountNavigator {
    fun showAccount(account: IosAccountBar)
    fun openOperation(id: String)
    fun repeatOperation(id: String)
    fun deleteOperation(id: String)
    fun openOccurrence(ruleId: String, date: String)
    fun postOccurrence(ruleId: String, date: String)
    fun openRule(ruleId: String)
    fun newLoanRule(accountId: String)
    fun openSchedule()

    /** `null` — a new goal. */
    fun openGoal(id: String?)
    fun openSplit(takeBack: Boolean)
    fun showMessage(text: String)

    /** Hidden or deleted: the list comes back. */
    fun close()
}

/** How many rows before the end the next page of days is asked for: a fast fling must not run into the end. */
private const val PREFETCH = 60
private const val PAGE_PAUSE_MILLIS = 300L

/** The card of an account: the balance, the goals or the terms, what is planned and the operations by day. */
class IosAccountScreen(koin: Koin, private val accountId: String, private val navigator: IosAccountNavigator) : IosAccountsPage(sheet = false) {
    private val card: AccountCardViewModel = keep("card", koin.get { parametersOf(accountId(accountId)) })
    private val goals: AccountGoalsViewModel = keep("goals", koin.get { parametersOf(accountId(accountId)) })
    private var closedOpen by mutableStateOf(false)

    init {
        scope.launch { card.messages.collect(navigator::showMessage) }
        scope.launch { goals.messages.collect(navigator::showMessage) }
        scope.launch { card.closed.collect { navigator.close() } }
        scope.launch {
            var shown: AccountCardUiState.Content? = null
            card.state.first { state ->
                val before = shown
                if (state is AccountCardUiState.Content) {
                    navigator.showAccount(bar(state))
                    shown = state
                }
                // Hidden here or in its form: the card goes, as the row does. One that was hidden already stays.
                state == AccountCardUiState.NotFound || state is AccountCardUiState.Content && before != null && !before.account.archived && state.account.archived
            }
            navigator.close()
        }
    }

    private fun bar(state: AccountCardUiState.Content) = IosAccountBar(
        title = state.account.name,
        archived = state.account.archived,
        hasOperations = state.hasOperations,
        takesTransfers = !state.account.inBudget,
    )

    fun setArchived(archived: Boolean) = card.setArchivedInCard(archived)

    fun delete() = card.delete()

    @Composable
    override fun Content() {
        val state by card.state.collectAsState()
        val goalsUi by goals.state.collectAsState()
        val content = state as? AccountCardUiState.Content ?: return
        val rows = remember(content, goalsUi, closedOpen) { iosAccountCard(content, goalsUi, closedOpen) }
        val swipes = remember { SwipeState() }
        LaunchedEffect(link) { link.onDragStart = swipes::close }
        val list = rememberLazyListState()
        if (content.hasMore) {
            LaunchedEffect(list, rows.size) {
                // Again and again: a page inside one long day adds no rows.
                while (true) {
                    snapshotFlow { list.firstVisibleItemIndex }.first { it > rows.size - PREFETCH }
                    card.loadMore()
                    delay(PAGE_PAUSE_MILLIS)
                }
            }
        }
        LinkedList(link, rows, state = list, menu = { menu(it) }) {
            items(rows, key = { it.key }, contentType = { it::class }) { Item(it, swipes) }
        }
    }

    private fun menu(item: IosCardItem): List<RowAction> = when (item) {
        is IosCardItem.Operation -> {
            val id = item.id.value.toString()
            listOf(RowAction("Изменить", "pencil") { navigator.openOperation(id) }) + listOfNotNull(repeat(item)) + delete(item)
        }
        is IosCardItem.Planned -> occurrenceActions(item)
        else -> emptyList()
    }

    private fun repeat(item: IosCardItem.Operation): RowAction? =
        if (item.debt) null else RowAction("Повторить", "repeat") { navigator.repeatOperation(item.id.value.toString()) }

    private fun delete(item: IosCardItem.Operation) = RowAction("Удалить", "trash", destructive = true) { navigator.deleteOperation(item.id.value.toString()) }

    private fun occurrenceActions(item: IosCardItem.Planned): List<RowAction> {
        val key = item.occurrence?.takeIf { item.due } ?: return emptyList()
        return listOf(
            RowAction("Провести", "checkmark") { navigator.postOccurrence(key.recurringOperationId.value.toString(), key.date.toString()) },
            RowAction("Пропустить", "forward.end") { card.skipInCard(key) },
        )
    }

    private fun run(action: CardAction) {
        when (action) {
            CardAction.Accruals -> card.toggleSchedule()
            CardAction.Rule -> ((card.state.value as? AccountCardUiState.Content)?.plan as? CardPlan.Loan)?.rule?.let { navigator.openRule(it.id.value.toString()) }
            CardAction.NewRule -> navigator.newLoanRule(accountId)
            CardAction.Schedule -> navigator.openSchedule()
            CardAction.Split -> navigator.openSplit(takeBack = false)
            CardAction.TakeBack -> navigator.openSplit(takeBack = true)
        }
    }

    @Composable
    private fun Item(item: IosCardItem, swipes: SwipeState) {
        val colors = IosTheme.colors
        when (item) {
            is IosCardItem.Hero -> IosHero(item.caption, item.amount, alarm = item.alarm, fraction = item.fraction, notes = item.notes)
            is IosCardItem.Header -> if (item.add) GoalsHeader(item.title) else GroupHeader(item.title, item.total, item.total?.let(::spokenAmount))
            is IosCardItem.Goal -> IosListRow(
                item.place, item.name, { navigator.openGoal(item.id.value.toString()) }, subtitle = item.line, amount = item.saved, fraction = item.fraction,
            ) { if (!IosTheme.type.huge) Box(Modifier.padding(horizontal = 6.dp)) { SfSymbol("flag.fill", 18f, colors.tint) } }
            is IosCardItem.Line -> GroupCell(item.place) {
                ValueRow(
                    item.title,
                    item.value,
                    onClick = item.action?.let { action -> { run(action) } },
                    subtitle = item.subtitle,
                    chevron = item.action == CardAction.Rule || item.action == CardAction.Schedule,
                    valueColor = if (item.alarm) colors.red else colors.secondary,
                    titleColor = if (item.alarm) colors.red else if (item.action == CardAction.NewRule) colors.tint else colors.label,
                )
            }
            is IosCardItem.ClosedToggle -> FoldRow("Закрытые", item.count, item.open) { closedOpen = !closedOpen }
            is IosCardItem.Planned -> IosListRow(
                item.place,
                item.title,
                { open(item) },
                subtitle = item.date,
                amount = item.amount,
                amountColor = if (item.income) colors.income else colors.secondary,
                subtitleColor = if (item.late) colors.red else colors.secondary,
                actions = occurrenceActions(item),
            ) { RowAvatar(sfSymbolOf(item.icon), colors.category(item.color)) }
            is IosCardItem.Operation -> OperationRow(item, swipes)
            IosCardItem.Empty -> EmptyNote("list.bullet", "Операций пока нет")
        }
    }

    private fun open(item: IosCardItem.Planned) {
        item.occurrence?.let { navigator.openOccurrence(it.recurringOperationId.value.toString(), it.date.toString()) }
        item.operation?.let { navigator.openOperation(it.value.toString()) }
    }

    @Composable
    private fun OperationRow(item: IosCardItem.Operation, swipes: SwipeState) {
        val colors = IosTheme.colors
        val repeat = remember(item) { repeat(item) }
        val delete = remember(item) { delete(item) }
        GroupCell(item.place, separatorInset = IosMetrics.TextInset) {
            SwipeRow(item.key, link, swipes, leading = repeat, trailing = delete) { onTap ->
                IosListRow(
                    place = null,
                    title = item.title,
                    onClick = onTap { navigator.openOperation(item.id.value.toString()) },
                    subtitle = item.party,
                    amount = item.amount,
                    titleColor = if (item.uncategorized) colors.orange else colors.label,
                    amountColor = if (item.income) colors.income else colors.label,
                    actions = listOfNotNull(repeat, delete),
                ) { RowAvatar(sfSymbolOf(item.avatar.iconName), colors.category(colorOf(item.avatar))) }
            }
        }
    }

    @Composable
    private fun GoalsHeader(title: String) {
        val add = { navigator.openGoal(null) }
        Row(verticalAlignment = Alignment.Bottom) {
            GroupHeader(title, null, modifier = Modifier.weight(1f))
            Box(
                Modifier
                    .clickable(interactionSource = null, indication = null, onClick = add)
                    .heightIn(min = 44.dp)
                    .padding(start = 12.dp, end = 32.dp, bottom = 7.dp)
                    .clearAndSetSemantics {
                        role = Role.Button
                        contentDescription = "Добавить цель"
                        onClick { add(); true }
                    },
                contentAlignment = Alignment.BottomEnd,
            ) { IosText("Добавить", IosTheme.type.body, IosTheme.colors.tint, maxLines = 1) }
        }
    }
}
