package app.moneta.feature.accounts.card

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtMoreButton
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.hasBankStatement
import app.moneta.core.model.money.Money
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.navigation.LoanScheduleRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.navigation.RecurringRoute
import app.moneta.feature.accounts.goals.AccountGoalsUi
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import app.moneta.feature.accounts.goals.GoalRowUi
import app.moneta.feature.accounts.list.AccountsDetail
import app.moneta.feature.accounts.logic.approxToday
import app.moneta.feature.accounts.navigation.AccountsSlots
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private const val RECENT = 6
private const val RECENT_TALL = 14

/** The card of an account beside the table of «Счета»: only reading; changes are on their own cards and screens. */
@Composable
internal fun AccountCard(
    accountId: String,
    slots: AccountsSlots,
    navigator: Navigator,
    onShow: (AccountsDetail) -> Unit,
    onClose: () -> Unit,
) {
    val id = runCatching { AccountId(Uuid.parse(accountId)) }.getOrNull()
    if (id == null) {
        LaunchedEffect(accountId) { onClose() }
        return
    }
    val viewModel = koinViewModel<AccountCardViewModel> { parametersOf(id) }
    val state by viewModel.state.collectAsState()
    val goals by koinViewModel<AccountGoalsViewModel> { parametersOf(id) }.state.collectAsState()
    val history by koinViewModel<AccountBalanceViewModel> { parametersOf(id) }.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val content = state as? AccountCardUiState.Content
    if (state == AccountCardUiState.NotFound) LaunchedEffect(accountId) { onClose() }
    if (content == null) return

    val account = content.account
    val plan = content.plan
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // The terms of a deposit or a loan do not fit the one line of a header.
            val terms = account.loanTerms != null
            MtCardHeader(account.name, onClose, subtitle = content.subtitle.takeUnless { terms }) {
                MtMoreButton(
                    listOfNotNull(
                        FabMenuItem("Изменить", "edit") { onShow(AccountsDetail.Edit(accountId)) },
                        FabMenuItem("Перевод", "swap_horiz") { navigator.navigateTo(transferRoute(accountId, account.type)) },
                        FabMenuItem("Сверить с выпиской", "compare_arrows") { navigator.navigateTo(ReconcileRoute(accountId)) }
                            .takeIf { account.type.hasBankStatement() },
                        FabMenuItem("Операции счёта", "receipt_long") { slots.openOperations(id) },
                    ),
                )
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Balance(content, terms)
                history?.let { AccountBalanceChart(it) }
                when (plan) {
                    is CardPlan.GoalOnly -> GoalBlock(plan.goal)
                    is CardPlan.Deposit -> {
                        plan.goal?.let { GoalBlock(it) }
                        Deposit(plan, viewModel::toggleSchedule)
                    }
                    is CardPlan.Loan -> Loan(plan, accountId, navigator)
                    null -> Unit
                }
                // A loan has no money to save; goals it already has stay visible.
                goals?.takeIf { account.type != AccountType.LOAN || it.goals.goals.isNotEmpty() }?.let { Goals(it, accountId, onShow) }
                content.planned?.let { Planned(it, navigator, onSkip = viewModel::skipInCard) }
                Recent(content, navigator) { slots.openOperations(id) }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
}

@Composable
private fun Balance(state: AccountCardUiState.Content, terms: Boolean) {
    val colors = MonetaTheme.colors
    val progress = (state.plan as? CardPlan.Loan)?.progress
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (progress != null) {
            Text("Осталось выплатить", style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Amount(progress.remaining, AmountKind.Balance, style = MonetaTheme.amountTypography.large)
        } else {
            // A loan is in the minus by design.
            Amount(
                state.balance,
                AmountKind.Balance,
                style = MonetaTheme.amountTypography.large,
                color = if (state.account.type == AccountType.LOAN) colors.onSurface else androidx.compose.ui.graphics.Color.Unspecified,
            )
        }
        state.convertedBalance?.let {
            Text(withCurrencyGlyphs(approxToday(it)), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (terms) {
            Text(withCurrencyGlyphs(state.subtitle), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (progress != null) {
            ProgressBar(progress.fraction, Modifier.padding(top = 4.dp))
            Text(withCurrencyGlyphs(progress.caption), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionTitle(title: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MonetaTheme.typography.titleSmall, color = MonetaTheme.colors.onSurface, modifier = Modifier.weight(1f))
        action()
    }
}

/** A clickable line of two: what it is and, under it, the figure, so that neither breaks in a narrow card. */
@Composable
private fun PlanLine(icon: String, label: String, value: String, trailingIcon: String, onClick: (() -> Unit)?) {
    val colors = MonetaTheme.colors
    val click = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        Modifier.fillMaxWidth().clip(MtShapes.sm).then(click).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 18.dp, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(label, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(
                withCurrencyGlyphs(value),
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = colors.onSurface,
            )
        }
        if (onClick != null) MtIcon(trailingIcon, size = 18.dp, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
}

@Composable
private fun Deposit(plan: CardPlan.Deposit, onToggle: () -> Unit) {
    val first = plan.accruals.firstOrNull() ?: return
    if (plan.expanded) {
        DepositBlock(plan, onToggle)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlanLine("percent", "Проценты ${first.date}", first.interest, "expand_more", onToggle)
        Note(DEPOSIT_NOTE)
    }
}

@Composable
private fun Loan(plan: CardPlan.Loan, accountId: String, navigator: Navigator) {
    val openSchedule = { navigator.navigateTo(LoanScheduleRoute(accountId)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val rule = plan.rule
        if (rule != null) {
            LinkRow(text = rule.text, trailingIcon = "chevron_right", leadingIcon = "event_repeat") { navigator.navigateTo(RecurringRoute) }
        } else if (plan.next != null) {
            Column(
                Modifier.fillMaxWidth().dashedBorder(1.5.dp, MonetaTheme.extendedColors.planned, MtShapes.md).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Note(NO_RULE_BANNER)
                WideButton(
                    "Создать",
                    { navigator.navigateTo(RecurringFormRoute(loanAccountId = accountId)) },
                    style = WideButtonStyle.Planned,
                )
            }
        }
        plan.next?.let {
            PlanLine("calendar_month", "Следующий платёж ${it.date}", it.payment, "chevron_right", openSchedule.takeIf { plan.schedule })
        }
        if (plan.schedule) {
            LinkRow("Весь график платежей", "chevron_right", leadingIcon = "table_rows", onClick = openSchedule)
            Note(LOAN_NOTE)
        } else {
            plan.note?.let { Note(it) }
        }
    }
}

@Composable
private fun Goals(ui: AccountGoalsUi, accountId: String, onShow: (AccountsDetail) -> Unit) {
    val colors = MonetaTheme.colors
    val block = ui.block
    var closedShown by rememberSaveable { mutableStateOf(false) }
    fun open(id: SavingsGoalId) = onShow(AccountsDetail.Goal(accountId, id.value.toString()))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Цели") {
            if (ui.canAdd) {
                WideButton("Добавить", { onShow(AccountsDetail.GoalForm(accountId)) }, style = WideButtonStyle.Text, icon = "add")
            }
        }
        if (block.open.isEmpty() && block.closed.isEmpty()) {
            Text("Целей пока нет", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        block.open.forEach { Goal(it) { open(it.id) } }
        if (block.open.isNotEmpty() || block.closed.isNotEmpty()) {
            Text(
                withCurrencyGlyphs(block.unassigned),
                style = MonetaTheme.typography.bodySmall,
                color = if (block.unassignedNegative) colors.error else colors.onSurfaceVariant,
            )
        }
        val hasGoals = block.open.isNotEmpty() || block.closed.isNotEmpty()
        if (hasGoals && (block.canSplit || block.unassignedNegative || block.closed.isNotEmpty())) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (block.canSplit) {
                    WideButton("Разложить", { onShow(AccountsDetail.Split(accountId)) }, style = WideButtonStyle.Outlined)
                }
                if (block.unassignedNegative) {
                    WideButton("Убрать из целей", { onShow(AccountsDetail.TakeBack(accountId)) }, style = WideButtonStyle.Outlined)
                }
                if (block.closed.isNotEmpty()) {
                    WideButton(
                        "Закрытые (${block.closed.size})",
                        { closedShown = !closedShown },
                        style = WideButtonStyle.Text,
                        icon = if (closedShown) "expand_less" else "expand_more",
                    )
                }
            }
        }
        if (closedShown) block.closed.forEach { Goal(it, Modifier.alpha(0.6f)) { open(it.id) } }
    }
}

@Composable
private fun Goal(row: GoalRowUi, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        modifier.fillMaxWidth().clip(MtShapes.sm).clickable(role = Role.Button, onClick = onClick).padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.name,
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(row.percentText, style = MonetaTheme.typography.labelLarge, color = colors.onSurface)
        }
        ProgressBar(row.percent / 100f)
        Text(withCurrencyGlyphs(row.line), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun Planned(block: AccountPlannedBlock, navigator: Navigator, onSkip: (OccurrenceKey) -> Unit) {
    Column {
        SectionTitle("Запланировано · ${block.rows.size}") {
            Text(
                withCurrencyGlyphs(formatAmount(block.total, AmountSign.Auto)),
                style = MonetaTheme.amountTypography.small,
                color = MonetaTheme.extendedColors.planned,
            )
        }
        block.rows.forEach { item ->
            when (item) {
                is AccountPlannedRow.Future -> PlannedLine(
                    title = item.row.title,
                    caption = item.badge,
                    amount = item.row.amount,
                    kind = item.row.amountKind,
                    onClick = { navigator.navigateTo(OperationEditorRoute(item.row.id.value.toString())) },
                )
                is AccountPlannedRow.Recurring -> {
                    val row = item.row
                    val rule = row.key.recurringOperationId.value.toString()
                    PlannedLine(
                        title = row.title,
                        caption = plannedCaption(row.badge, row.subtitle),
                        amount = row.amount,
                        kind = row.amountKind,
                        onClick = { navigator.navigateTo(RecurringFormRoute(recurringId = rule)) },
                        late = row.overdue,
                    ) {
                        if (row.actionable) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WideButton(
                                    "Провести",
                                    { navigator.navigateTo(OperationEditorRoute(recurringId = rule, occurrenceDate = row.key.date.toString())) },
                                    style = WideButtonStyle.Planned,
                                )
                                WideButton("Пропустить", { onSkip(row.key) }, style = WideButtonStyle.Text)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The separator only when there is something on both sides of it. */
internal fun plannedCaption(badge: String, subtitle: String): String =
    listOf(badge, subtitle).filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
private fun PlannedLine(
    title: String,
    caption: String,
    amount: Money,
    kind: AmountKind,
    onClick: () -> Unit,
    late: Boolean = false,
    actions: @Composable () -> Unit = {},
) {
    val colors = MonetaTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(MtShapes.sm).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
                Text(
                    withCurrencyGlyphs(caption),
                    style = MonetaTheme.typography.bodySmall,
                    color = if (late) colors.error else MonetaTheme.extendedColors.planned,
                )
            }
            Amount(amount, kind, style = MonetaTheme.amountTypography.small)
        }
        actions()
    }
}

/** The last operations of the account: a few, the rest are in «Операции». */
@Composable
private fun Recent(state: AccountCardUiState.Content, navigator: Navigator, onOpenTable: () -> Unit) {
    val colors = MonetaTheme.colors
    var left = if (LocalWindowLayout.current.size == WideSize.ExtraLarge) RECENT_TALL else RECENT
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.operations.isEmpty()) "Операций пока нет" else "Последние операции",
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            WideButton("Открыть таблицей", onOpenTable, style = WideButtonStyle.Text, padding = 8.dp)
        }
        for (day in state.operations) {
            if (left <= 0) break
            val rows = day.rows.take(left)
            left -= rows.size
            Text(
                day.header,
                style = MonetaTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            rows.forEach { row ->
                Row(
                    Modifier.fillMaxWidth().clip(MtShapes.sm)
                        .clickable(role = Role.Button) { navigator.navigateTo(OperationEditorRoute(row.id.value.toString())) }
                        .padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        row.title,
                        style = MonetaTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Amount(row.amount, row.amountKind, style = MonetaTheme.amountTypography.small)
                }
            }
        }
    }
}
