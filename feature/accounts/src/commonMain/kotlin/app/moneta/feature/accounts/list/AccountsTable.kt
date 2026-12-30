package app.moneta.feature.accounts.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtSkeleton
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.hasBankStatement
import app.moneta.core.navigation.BudgetRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.core.navigation.UncategorizedRoute
import app.moneta.feature.accounts.logic.AccountsTableRows
import app.moneta.feature.accounts.logic.TableFold
import app.moneta.feature.accounts.logic.capitalLine
import app.moneta.feature.accounts.logic.kind
import app.moneta.feature.accounts.logic.typeLabel
import app.moneta.feature.accounts.navigation.AccountsSlots
import org.koin.compose.viewmodel.koinViewModel

private val SidePadding = 18.dp

/** «Счета» on a wide window: the title, the equation of the budget money, the table. */
@Composable
internal fun AccountsTable(
    state: AccountsUiState,
    card: MtCardState<AccountsDetail>,
    navigator: Navigator,
    slots: AccountsSlots,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        Title(card, navigator)
        val content = state as? AccountsUiState.Content
        if (content == null) {
            MtSkeleton(SkeletonKind.Cards)
            return@Column
        }
        val summary = content.summary
        if (summary.inBudget.items.isEmpty() && summary.offBudget.items.isEmpty() && summary.hidden.isEmpty() && summary.debts == null) {
            NoAccounts { card.show(AccountsDetail.New()) }
            return@Column
        }
        EquationBar(
            content,
            onOpenBudget = { navigator.navigateTo(BudgetRoute()) },
            onOpenUncategorized = { navigator.navigateTo(UncategorizedRoute) },
            modifier = Modifier.fillMaxWidth().padding(start = SidePadding, end = SidePadding, bottom = 10.dp),
        )
        Rows(content, card, navigator, slots)
    }
}

@Composable
private fun Rows(
    content: AccountsUiState.Content,
    card: MtCardState<AccountsDetail>,
    navigator: Navigator,
    slots: AccountsSlots,
) {
    val viewModel = koinViewModel<AccountsTableViewModel>()
    val month by viewModel.state.collectAsState()
    val window = LocalWindowLayout.current
    val size = window.size ?: WideSize.Compact
    val guard = LocalLeaveGuard.current
    val scope = rememberCoroutineScope()
    val table = rememberMtTableState<String>()
    val host = remember(card, table, guard, scope) { AccountsHost(card, table, guard, scope) }
    var hiddenShown by rememberSaveable { mutableStateOf(false) }
    var settledShown by rememberSaveable { mutableStateOf(false) }
    val rows = remember(content.summary, month, hiddenShown, settledShown) {
        AccountsTableRows.of(content.summary, month?.turnover, hiddenShown, settledShown)
    }
    val doubleClick = LocalViewConfiguration.current.doubleTapTimeoutMillis
    SideEffect {
        host.cardOverlays = size.cardOverlays
        host.doubleClickMillis = doubleClick
        host.rows = rows
        host.openOperations = slots.openOperations
        host.onFold = { if (it == TableFold.Hidden) hiddenShown = !hiddenShown else settledShown = !settledShown }
    }
    val colors = AccountsColors(MonetaTheme.colors.surfaceContainerHigh, MonetaTheme.extendedColors.amountIncome)
    val currentMonth by rememberUpdatedState(month)
    val columns = remember(size, content.mainCurrency, month?.today, colors.avatar, colors.income) {
        accountsColumns(size, content.mainCurrency, month?.today, colors) { currentMonth }
    }

    // The mark of the current row follows the card, wherever it was opened from.
    val followed = rowKeyOf(card.shown, rows, table.current)
    val listed = followed != null && rows.any { it.key == followed }
    LaunchedEffect(followed, listed) {
        if (followed == null || !listed) return@LaunchedEffect
        // The table gets the rows with the next composition.
        withFrameNanos {}
        table.select(followed)
    }
    // Marking rows has nothing to act on.
    LaunchedEffect(table) { snapshotFlow { table.marked }.collect { if (it.isNotEmpty()) table.clearMarks() } }
    MtShortcuts { host.onShortcut(it) }

    MtTable(
        rows = rows,
        key = { it.key },
        columns = columns,
        state = table,
        rowDescription = { it.description() },
        kind = { it.kind() },
        onCurrent = { host.onCurrent(it) },
        onHit = { host.onHit(it) },
        onKey = { host.onTableKey(it) },
        rowHeight = 42.dp,
    )

    host.menu?.let { menu ->
        val account = month?.accounts?.get(menu.accountId)
        if (account == null) {
            SideEffect { host.menu = null }
        } else {
            MtAnchoredMenu(
                menu.anchor,
                listOfNotNull(
                    MtMenuEntry.Item("Операции счёта", icon = "receipt_long") { slots.openOperations(menu.accountId) },
                    MtMenuEntry.Item("Изменить", icon = "edit") { host.edit(menu.accountId) },
                    MtMenuEntry.Item("Сверить с выпиской", icon = "compare_arrows") {
                        navigator.navigateTo(ReconcileRoute(menu.accountId.value.toString()))
                    }.takeIf { account.type.hasBankStatement() },
                ),
                onDismiss = { host.menu = null },
            )
        }
    }
}

@Composable
private fun Title(card: MtCardState<AccountsDetail>, navigator: Navigator) {
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var adding by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = SidePadding, end = SidePadding, top = 13.dp, bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Счета",
            style = MonetaTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
            color = MonetaTheme.colors.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        WideButton("Сверить с выпиской", { navigator.navigateTo(ReconcileRoute()) }, style = WideButtonStyle.Outlined, icon = "fact_check")
        WideButton("Добавить", { adding = true }, Modifier.menuAnchor { anchor = it }, icon = "add")
    }
    if (adding) {
        val types = listOf(AccountType.CARD, AccountType.CASH, AccountType.BANK_ACCOUNT, AccountType.DEPOSIT, AccountType.LOAN)
        val entries = types.map { type ->
            MtMenuEntry.Item(typeLabel(type), icon = type.iconName()) { card.show(AccountsDetail.New(type)) }
        } + MtMenuEntry.Divider + MtMenuEntry.Item("Долг", icon = "handshake") { card.show(AccountsDetail.Debt()) }
        MtAnchoredMenu(anchor, entries, { adding = false })
    }
}

@Composable
private fun NoAccounts(onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(SidePadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        MtIcon("account_balance_wallet", size = 48.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        Text("Счетов пока нет", style = MonetaTheme.typography.bodyLarge, color = MonetaTheme.colors.onSurfaceVariant)
        WideButton("Добавить счёт", onAdd, icon = "add")
    }
}

/** The column beside the table while nothing is chosen. */
@Composable
internal fun AccountsEmptyCard(state: AccountsUiState) {
    val content = state as? AccountsUiState.Content ?: return
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        content.summary.ratesCaption?.let {
            Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        capitalLine(content.summary)?.let {
            Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
        }
        Text(
            "Щёлкните по счёту: здесь будет его график, цели и последние операции. Двойной щелчок откроет операции счёта.",
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Start,
            modifier = Modifier.widthIn(max = 320.dp),
        )
    }
}
