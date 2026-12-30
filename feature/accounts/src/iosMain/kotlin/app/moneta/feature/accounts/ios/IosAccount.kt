package app.moneta.feature.accounts.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.iosDayTitle
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.plan.DepositAccrual
import app.moneta.core.model.account.plan.accruals
import app.moneta.core.model.account.plan.endDate
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.accounts.card.AccountCardUiState
import app.moneta.feature.accounts.card.AccountOperationRow
import app.moneta.feature.accounts.card.AccountPlannedRow
import app.moneta.feature.accounts.card.CardPlan
import app.moneta.feature.accounts.goals.AccountGoalsUi
import app.moneta.feature.accounts.goals.GoalRowUi
import app.moneta.feature.accounts.logic.approx
import app.moneta.feature.accounts.logic.depositTermsText
import app.moneta.feature.accounts.logic.loanPlanOf

/** What a line of the card does when it is touched. */
internal enum class CardAction { Accruals, Rule, NewRule, Schedule, Split, TakeBack }

/** A row of the card of an account on the iPhone. The heights are estimates at the usual text size. */
internal sealed interface IosCardItem : LinkedItem {

    data class Hero(val caption: String, val amount: String, val alarm: Boolean, val fraction: Float?, val notes: List<String>) : IosCardItem {
        override val key = "hero"
        override val height = 82f + notes.size * 20f
    }

    /** [add] — «Добавить» on the right, a new goal. */
    data class Header(override val key: String, val title: String, val total: String?, val add: Boolean = false) : IosCardItem {
        override val height = 51f
    }

    data class Goal(val id: SavingsGoalId, val name: String, val saved: String, val line: String, val fraction: Float, val place: RowPlace) : IosCardItem {
        override val key = "goal-${id.value}"
        override val height = 76f
    }

    data class Line(
        override val key: String,
        val title: String,
        val value: String,
        val subtitle: String?,
        val action: CardAction?,
        val alarm: Boolean,
        val place: RowPlace,
    ) : IosCardItem {
        override val height = if (subtitle == null) 52f else 58f
    }

    data class ClosedToggle(val count: Int, val open: Boolean) : IosCardItem {
        override val key = "closed"
        override val height = 52f
    }

    /** [occurrence] — a payment of a rule, `null` for an operation dated ahead; [due] — it can be posted now. */
    data class Planned(
        override val key: String,
        val title: String,
        val date: String,
        val amount: String,
        val income: Boolean,
        val late: Boolean,
        val due: Boolean,
        val icon: String,
        val color: CategoryColor,
        val occurrence: OccurrenceKey?,
        val operation: OperationId?,
        val place: RowPlace,
    ) : IosCardItem {
        override val height = 58f
    }

    data class Operation(
        val id: OperationId,
        val title: String,
        val party: String?,
        val amount: String,
        val income: Boolean,
        val uncategorized: Boolean,
        val debt: Boolean,
        val avatar: OperationAvatar,
        val place: RowPlace,
    ) : IosCardItem {
        override val key = "operation-${id.value}"
        override val height = 58f
    }

    data object Empty : IosCardItem {
        override val key = "empty"
        override val height = 380f
    }
}

private fun signed(money: Money) = formatAmount(money, AmountSign.Explicit)

/** The card of the iPhone from the shared state. */
internal fun iosAccountCard(state: AccountCardUiState.Content, goals: AccountGoalsUi?, closedOpen: Boolean): List<IosCardItem> = buildList {
    add(hero(state))
    // A loan has no money to save; goals it already has stay visible.
    if (goals != null && (state.account.type != AccountType.LOAN || goals.goals.goals.isNotEmpty())) addGoals(goals, closedOpen)
    when (val plan = state.plan) {
        is CardPlan.Deposit -> addDeposit(state, plan)
        is CardPlan.Loan -> addLoan(state, plan)
        is CardPlan.GoalOnly, null -> Unit
    }
    addPlanned(state)
    state.operations.forEach { day ->
        add(IosCardItem.Header("day-${day.date}", iosDayTitle(day.date, state.today), day.spent?.let { formatAmount(it, AmountSign.Minus) }))
        day.rows.forEachIndexed { index, row -> add(operation(row, RowPlace.of(index, day.rows.size))) }
    }
    if (state.operations.isEmpty() && state.planned == null) add(IosCardItem.Empty)
}

private fun hero(state: AccountCardUiState.Content): IosCardItem.Hero {
    val progress = (state.plan as? CardPlan.Loan)?.progress
    // What is left to pay is told without the minus of the account.
    val converted = state.convertedBalance?.let { "≈\u00A0${formatAmount(it, if (progress != null) AmountSign.None else AmountSign.Auto, wholeUnits = true)}" }
    return IosCardItem.Hero(
        caption = if (progress != null) "Осталось выплатить" else "Баланс",
        amount = formatAmount(progress?.remaining ?: state.balance, AmountSign.Auto),
        // A loan is in the minus by design.
        alarm = state.account.type != AccountType.LOAN && state.balance.amountMinor < 0,
        fraction = progress?.fraction,
        notes = listOfNotNull(converted, progress?.caption?.removeSuffix(" тела")?.replaceFirstChar { it.uppercase() }),
    )
}

private class LineDraft(
    val key: String,
    val title: String,
    val value: String,
    val action: CardAction? = null,
    val subtitle: String? = null,
    val alarm: Boolean = false,
) {
    fun at(place: RowPlace) = IosCardItem.Line(key, title, value, subtitle, action, alarm, place)
}

private fun MutableList<IosCardItem>.addLines(lines: List<LineDraft>) =
    lines.forEachIndexed { index, line -> add(line.at(RowPlace.of(index, lines.size))) }

private fun MutableList<IosCardItem>.addGoals(ui: AccountGoalsUi, closedOpen: Boolean) {
    val open = ui.block.open
    val closed = ui.block.closed
    if (!ui.canAdd && open.isEmpty() && closed.isEmpty()) return
    add(IosCardItem.Header("goals", "Цели", null, add = ui.canAdd))
    if (open.isNotEmpty() || closed.isNotEmpty()) {
        open.forEachIndexed { index, row -> add(goal(ui, row, RowPlace(first = index == 0, last = false))) }
        val unassigned = Money(ui.goals.unassignedMinor, ui.account.currency)
        val line = if (ui.block.unassignedNegative) {
            LineDraft("unassigned", "Разложено больше, чем на счёте", formatAmount(unassigned, AmountSign.None), CardAction.TakeBack, alarm = true)
        } else {
            LineDraft("unassigned", "Не разложено", formatAmount(unassigned, AmountSign.Auto), CardAction.Split.takeIf { ui.block.canSplit })
        }
        add(line.at(RowPlace(first = open.isEmpty(), last = true)))
    }
    if (closed.isNotEmpty()) {
        add(IosCardItem.ClosedToggle(closed.size, closedOpen))
        if (closedOpen) closed.forEachIndexed { index, row -> add(goal(ui, row, RowPlace.of(index, closed.size))) }
    }
}

private fun goal(ui: AccountGoalsUi, row: GoalRowUi, place: RowPlace): IosCardItem.Goal {
    val state = ui.goals.goals.first { it.goal.id == row.id }
    val target = formatAmount(Money(state.goal.targetMinor, ui.account.currency), AmountSign.None)
    return IosCardItem.Goal(
        id = row.id,
        name = row.name,
        saved = formatAmount(Money(state.savedMinor, ui.account.currency), AmountSign.Auto),
        // The shared line starts with «saved из target»: the saved money stands on the right here.
        line = "из $target · ${row.line.substringAfter(" · ").replace("≈ ", "≈\u00A0").replace("в месяц", "в\u00A0месяц")}",
        fraction = row.percent / 100f,
        place = place,
    )
}

private fun MutableList<IosCardItem>.addDeposit(state: AccountCardUiState.Content, plan: CardPlan.Deposit) {
    val terms = state.account.loanTerms ?: return
    val texts = depositTermsText(terms).split(" · ")
    add(IosCardItem.Header("terms", "Условия", null))
    addLines(
        listOf(LineDraft("rate", "Ставка", texts.first(), subtitle = texts.getOrNull(1))) +
            accrualLines(accruals(state.balance.amountMinor, terms, state.today, null), state, endless = terms.endDate() == null, plan.expanded) +
            listOfNotNull(texts.firstOrNull { it.startsWith("до ") }?.let { LineDraft("term", "Срок", it) }),
    )
}

/** How many payments of a deposit without a term are shown: they never end. */
private const val ENDLESS_ACCRUALS = 4

/** The next interest, and under it the rest once it is touched. */
private fun accrualLines(all: List<DepositAccrual>, state: AccountCardUiState.Content, endless: Boolean, expanded: Boolean): List<LineDraft> {
    val rows = if (endless) all.take(ENDLESS_ACCRUALS) else all
    return rows.take(if (expanded) rows.size else 1).mapIndexed { index, accrual ->
        val date = RuDates.dayMonth(accrual.date) + if (accrual.date.year == state.today.year) "" else " ${accrual.date.year}"
        val interest = "≈\u00A0${formatAmount(approx(accrual.interestMinor, state.account.currency), AmountSign.None, wholeUnits = true)}"
        if (index == 0) {
            LineDraft("accrual", "Проценты ${RuDates.dayMonth(accrual.date)}", interest, CardAction.Accruals.takeIf { rows.size > 1 })
        } else {
            LineDraft("accrual-${accrual.date}", date, interest)
        }
    }
}

private fun MutableList<IosCardItem>.addLoan(state: AccountCardUiState.Content, plan: CardPlan.Loan) {
    val terms = state.account.loanTerms
    val rule = plan.rule
    val next = plan.next
    val lines = listOfNotNull(
        when {
            rule != null -> LineDraft("rule", "Регулярный платёж", formatAmount(rule.amount, AmountSign.None), CardAction.Rule, subtitle = rule.period)
            next != null -> LineDraft("next", "Следующий платёж", next.payment, subtitle = next.date)
            else -> null
        },
        if (rule == null && next != null) LineDraft("new-rule", "Создать регулярный платёж", "", CardAction.NewRule) else null,
        terms?.let {
            val rate = "${it.interestRatePercent.toPlainString().replace('.', ',')}\u00A0%"
            val kind = loanPlanOf(state.account)?.let { loan -> if (loan.kind == LoanPaymentKind.ANNUITY) ", аннуитет" else ", дифференцированный" }
            LineDraft("rate", "Ставка", rate + kind.orEmpty())
        },
        if (plan.schedule) LineDraft("schedule", "График платежей", "", CardAction.Schedule) else plan.note?.let { LineDraft("note", it, "") },
    )
    addLines(lines)
}

private fun MutableList<IosCardItem>.addPlanned(state: AccountCardUiState.Content) {
    val planned = state.planned ?: return
    add(IosCardItem.Header("planned", "Запланировано", signed(planned.total)))
    planned.rows.forEachIndexed { index, item ->
        val place = RowPlace.of(index, planned.rows.size)
        val amount = signed(item.effect)
        val income = item.effect.amountMinor > 0
        when (item) {
            is AccountPlannedRow.Recurring -> {
                val row = item.row
                add(
                    IosCardItem.Planned(
                        item.key, plannedTitle(row.title, income), if (row.overdue) row.badge else RuDates.dayMonth(row.date), amount, income,
                        late = row.overdue, due = row.actionable, icon = row.icon, color = row.color, occurrence = row.key, operation = null, place = place,
                    ),
                )
            }
            is AccountPlannedRow.Future -> {
                val shown = operation(item.row, place)
                add(
                    IosCardItem.Planned(
                        item.key, shown.title, RuDates.dayMonth(item.date), amount, income, late = false, due = false,
                        icon = item.row.avatar.iconName, color = colorOf(item.row.avatar), occurrence = null, operation = item.row.id, place = place,
                    ),
                )
            }
        }
    }
}

private fun operation(row: AccountOperationRow, place: RowPlace): IosCardItem.Operation {
    val debt = row.avatar.iconName == "handshake"
    return IosCardItem.Operation(
        id = row.id,
        title = when {
            row.amountKind != AmountKind.Transfer -> shortTitle(row.title)
            row.effect.amountMinor < 0 -> "Перевод на счёт"
            else -> "Перевод со счёта"
        },
        party = row.party,
        amount = signed(row.effect),
        income = row.effect.amountMinor > 0,
        uncategorized = row.amountKind == AmountKind.Expense && row.avatar.iconName == "help",
        debt = debt,
        avatar = row.avatar,
        place = place,
    )
}

internal fun colorOf(avatar: OperationAvatar): CategoryColor = (avatar as? OperationAvatar.Category)?.color ?: CategoryColor.Graphite

/** «Карта → Кредит» of a transfer: on the card of an account one of the two is known. */
private fun plannedTitle(title: String, income: Boolean): String {
    val sides = title.split(" → ")
    if (sides.size != 2) return shortTitle(title)
    return if (income) "Перевод: ${sides.first()}" else "Перевод: ${sides.last()}"
}

/** The name of the envelope alone: its group is a level above. */
private fun shortTitle(title: String): String = title.substringAfterLast(" / ")
