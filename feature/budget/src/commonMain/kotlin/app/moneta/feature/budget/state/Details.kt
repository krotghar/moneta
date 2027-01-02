package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.content.EnvelopeNote
import app.moneta.core.designsystem.content.EnvelopeNoteKind
import app.moneta.core.designsystem.content.EnvelopeRowUi
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.content.secondSum
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RecurrenceText
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.budget.ui.ALLOCATED_TO_GROUP
import app.moneta.feature.budget.ui.FROM_SAVINGS_TITLE
import app.moneta.feature.budget.ui.GROUP_CAPTION
import app.moneta.feature.budget.ui.carryTitle
import app.moneta.feature.budget.ui.envelopeCaption
import app.moneta.feature.budget.ui.envelopeData
import app.moneta.feature.budget.ui.envelopeNote
import app.moneta.feature.budget.ui.groupNote
import app.moneta.feature.budget.ui.leftOf
import app.moneta.feature.budget.ui.minusOf
import app.moneta.feature.budget.ui.overspendingOf
import app.moneta.feature.budget.ui.partTitle
import app.moneta.feature.budget.ui.uncoveredWarning
import app.moneta.feature.budget.ui.writtenOffNote
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlin.math.abs

/** A line of what a figure is made of; [sign] — how its amount is written. */
internal data class DetailsLine(
    val title: String,
    val amount: Money,
    val sign: AmountSign = AmountSign.Explicit,
    val caption: String? = null,
)

/** The lines of a figure and the figure: the lines add up to [total]. */
internal data class DetailsSum(val lines: List<DetailsLine>, val total: DetailsLine)

/** «Доступно» of an envelope; before the budget start — what is left of the plan. */
internal fun envelopeLines(envelope: EnvelopeUi, state: BudgetUiState.Ready): DetailsSum {
    val lines = envelopeParts(envelope).map { part ->
        val writtenOff = overspendingOf(state, envelope.categoryId).takeIf { part.kind == PartKind.Carry }
        DetailsLine(partTitle(part, state.month), part.amount, caption = writtenOff?.let { writtenOff(-it.amount, state.month) })
    }
    return DetailsSum(lines, totalLine(leftOf(envelope), state))
}

/** «Доступно» of a group: what its own money covered in the subcategories cancels out inside it. */
internal fun groupLines(members: GroupMembers, state: BudgetUiState.Ready): DetailsSum {
    val currency = state.mainCurrency
    val parts = members.all.flatMap(::envelopeParts)
    fun sum(kind: PartKind) = parts.filter { it.kind == kind }.map { it.amount }.sum(currency)
    val writtenOff = members.all.mapNotNull { overspendingOf(state, it.categoryId)?.amount }
    val own = members.own?.allocated?.total ?: Money.zero(currency)
    val lines = listOfNotNull(
        DetailsLine(
            carryTitle(state.month), sum(PartKind.Carry),
            caption = writtenOff.takeIf { it.isNotEmpty() }?.let { writtenOff(-it.sum(currency), state.month) },
        ).takeIf { !state.isBeforeStart },
        DetailsLine(ALLOCATED_TO_GROUP, own).takeIf { !own.isZero },
        DetailsLine("Распределено в подкатегории", members.children.map { it.allocated.total }.sum(currency)),
        DetailsLine(Words.SPENT, sum(PartKind.Spent)),
        DetailsLine("Возвраты", sum(PartKind.Refunds)).takeIf { !it.amount.isZero },
    )
    return DetailsSum(lines, totalLine(members.all.map(::leftOf).sum(currency), state))
}

private fun totalLine(amount: Money, state: BudgetUiState.Ready) =
    DetailsLine(if (state.isBeforeStart) "Осталось по плану" else "Доступно", amount, AmountSign.Auto)

private fun writtenOff(amount: Money, month: YearMonth): String = writtenOffNote(formatAmount(amount, AmountSign.None), month)

/** A row of money in a card; only a row of an operation ([operationId]) opens something. */
internal data class DetailsOperation(val operationId: OperationId?, val row: OperationRowUi)

/** [refund] — money that came back to an envelope. */
internal fun operationRowUi(line: BreakdownLine.OperationLine, state: BudgetUiState.Ready, refund: Boolean = false): OperationRowUi {
    val names = state.names
    val note = names.operations[line.operationId]
    val category = line.categoryId?.let(names.categories::get)
    val title = when (line.kind) {
        OperationKind.TRANSFER ->
            listOf(note?.transferFrom, note?.transferTo).joinToString(" → ") { id -> id?.let(names.accounts::get) ?: "—" }
        OperationKind.DEBT -> listOfNotNull("Долг", note?.payee).joinToString(" · ")
        OperationKind.INCOME, OperationKind.EXPENSE -> category ?: Words.NO_CATEGORY
    }
    val visual = line.categoryId?.let(names.visuals::get)
    val account = Money(abs(line.original.amountMinor), line.original.currency)
    val purchase = note?.purchase?.let { Money(abs(it.amountMinor), it.currency) }
    return OperationRowUi(
        title = title,
        subtitle = listOfNotNull(
            RuDates.dayMonthShort(line.date),
            note?.payee.takeIf { line.kind != OperationKind.DEBT },
            note?.comment,
        ).joinToString(" · "),
        avatar = when {
            line.kind == OperationKind.TRANSFER -> OperationAvatar.Transfer
            line.kind == OperationKind.DEBT -> OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite)
            visual == null -> OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
            else -> OperationAvatar.Category(visual.icon, visual.color)
        },
        amount = purchase ?: account,
        amountKind = when {
            line.kind == OperationKind.TRANSFER -> AmountKind.Transfer
            line.amount.amountMinor > 0 -> AmountKind.Income
            else -> AmountKind.Expense
        },
        mark = when {
            refund -> OperationMark.Refund
            note?.recurring == true -> OperationMark.Recurring
            else -> null
        },
        // By the rules of the feed: a purchase in another currency says what left the account.
        second = when {
            purchase != null -> secondSum(account, exact = true)
            line.amount.currency != account.currency -> secondSum(Money(abs(line.amount.amountMinor), line.amount.currency), exact = false)
            else -> null
        },
        tags = note?.tags.orEmpty(),
        reconciled = note?.reconciled == true,
    )
}

/** An awaited occurrence of a recurring rule. */
internal data class DetailsPlanned(val recurringId: RecurringOperationId, val date: LocalDate, val row: PlannedRowUiContent)

internal fun plannedRowUi(
    line: BreakdownLine.ExpectedRecurringLine,
    envelope: EnvelopeUi,
    state: BudgetUiState.Ready,
): PlannedRowUiContent {
    val rule = state.names.recurring[line.recurringOperationId]
    val today = state.today
    val late = today != null && line.date < today
    return PlannedRowUiContent(
        title = envelope.name,
        subtitle = listOfNotNull(rule?.payee ?: rule?.comment, rule?.accountId?.let(state.names.accounts::get)).joinToString(" · "),
        icon = envelope.visual.icon,
        badge = if (today != null && line.date <= today) RecurrenceText.dueBadge(line.date, today) else RuDates.dayMonthShort(line.date),
        late = late,
        amount = Money(abs(line.original.amountMinor), line.original.currency),
        amountKind = AmountKind.PlannedExpense,
    )
}

internal enum class DetailActionKind { CoverFromFree, Take, Edit, Give, ReturnRest }

/** A button of a card; [amount] — what «Покрыть» covers. */
internal data class DetailAction(val kind: DetailActionKind, val amount: Money? = null)

/**
 * The buttons of an envelope or a group, the first one the main. They act on the category's own envelope: a group is short
 * of its own minus and of what it could not cover in the subcategories. Nothing before the budget start and [overForm] —
 * in a card that lies over a form. [overAmount] — opened from the sum, all but its change. The return works on the [current] month, so past months do not offer it.
 */
internal fun detailActions(
    state: BudgetUiState.Ready,
    categoryId: CategoryId,
    current: YearMonth,
    overForm: Boolean = false,
    editsGroup: Boolean = false,
    overAmount: Boolean = false,
): List<DetailAction> {
    if (overForm && !editsGroup || !state.canEdit) return emptyList()
    val own = state.envelopes.firstOrNull { it.categoryId == categoryId } ?: return emptyList()
    if (overForm) {
        return listOfNotNull(DetailAction(DetailActionKind.Edit).takeIf { own.role == EnvelopeRole.Pool && !own.archived })
    }
    val uncovered = state.groups.firstOrNull { it.categoryId == categoryId && it.hasSubcategories }?.uncoveredTotal
        ?: Money.zero(state.mainCurrency)
    val missing = uncovered + minusOf(own, state.mainCurrency)
    val take = DetailAction(DetailActionKind.Take)
    val actions = when {
        missing.amountMinor > 0 -> listOfNotNull(
            DetailAction(DetailActionKind.CoverFromFree, missing),
            take,
            DetailAction(DetailActionKind.Edit).takeIf { !own.archived },
        )
        !own.archived -> listOf(DetailAction(DetailActionKind.Edit), take, DetailAction(DetailActionKind.Give))
        leftOf(own).amountMinor > 0 && state.month >= maxOf(current, state.startMonth) ->
            listOf(DetailAction(DetailActionKind.ReturnRest))
        else -> emptyList()
    }
    return if (overAmount) actions.filterNot { it.kind == DetailActionKind.Edit } else actions
}

/** The card of an envelope or of a group, from top to bottom. */
internal data class DetailsUi(
    val title: String,
    val subtitle: String?,
    val visual: CategoryVisual,
    val amount: Money,
    val sum: DetailsSum,
    /** What happens to a minus that is not covered. */
    val warning: String?,
    /** What the group's own money did for the subcategories. */
    val note: EnvelopeNote?,
    val actions: List<DetailAction>,
    /** The awaited recurring expenses and their sum, positive. */
    val planned: List<DetailsPlanned>,
    val plannedTotal: Money,
    /** «не хватит N на регулярные». */
    val shortage: EnvelopeNote?,
    val children: List<Pair<CategoryId, EnvelopeRowUi>>,
    /** Of the month, the newest first. */
    val operations: List<DetailsOperation>,
)

/** `null` — the category has no envelope in this month. */
internal fun detailsOf(
    state: BudgetUiState.Ready,
    categoryId: CategoryId,
    current: YearMonth,
    overForm: Boolean = false,
    editsGroup: Boolean = false,
    overAmount: Boolean = false,
): DetailsUi? {
    val group = state.groups.firstOrNull { it.categoryId == categoryId && it.hasSubcategories }
    val own = state.envelopes.firstOrNull { it.categoryId == categoryId }
    if (group == null && own == null) return null
    val members = group?.let { groupMembers(state, it) } ?: GroupMembers(own, emptyList())
    val currency = state.mainCurrency
    val sum = if (group == null) envelopeLines(requireNotNull(own), state) else groupLines(members, state)
    val missing = (group?.uncoveredTotal ?: Money.zero(currency)) + (own?.let { minusOf(it, currency) } ?: Money.zero(currency))
    val planned = members.all
        .flatMap { envelope -> envelope.expected?.lines.orEmpty().filterIsInstance<BreakdownLine.ExpectedRecurringLine>().map { envelope to it } }
        .sortedBy { (_, line) -> line.date }
    val operations = members.all
        .flatMap { it.activity.lines }
        .filterIsInstance<BreakdownLine.OperationLine>()
        .sortedByDescending { it.date }
    return DetailsUi(
        title = group?.name ?: requireNotNull(own).name,
        subtitle = when {
            own?.archived == true -> "в архиве"
            group != null -> GROUP_CAPTION
            else -> own?.groupName.takeIf { own?.role == EnvelopeRole.Child }
        },
        visual = group?.visual ?: requireNotNull(own).visual,
        amount = sum.total.amount,
        sum = sum,
        warning = missing.takeIf { state.canEdit && it.amountMinor > 0 }?.let { uncoveredWarning(it, state.month) },
        note = group?.let { groupNote(it, collapsed = true) },
        actions = detailActions(state, categoryId, current, overForm, editsGroup, overAmount),
        planned = planned.map { (envelope, line) ->
            DetailsPlanned(line.recurringOperationId, line.date, plannedRowUi(line, envelope, state))
        },
        plannedTotal = planned.map { (_, line) -> Money(abs(line.amount.amountMinor), line.amount.currency) }.sum(currency),
        shortage = own?.let(::envelopeNote)?.takeIf { it.kind == EnvelopeNoteKind.Warning },
        children = members.children.takeIf { group != null }.orEmpty()
            .map { it.categoryId to envelopeData(it, envelopeCaption(it, state.month)) },
        operations = operations.map {
            // Money that came into an envelope came back to it.
            DetailsOperation(it.operationId, operationRowUi(it, state, refund = it.amount.amountMinor > 0 && it.kind == OperationKind.INCOME))
        },
    )
}

/** A titled list under what «Свободно» is made of. */
internal data class DetailsSection(val title: String, val total: Money, val rows: List<DetailsOperation>)

internal data class FreeDetails(val sum: DetailsSum, val sections: List<DetailsSection>)

/** «Свободно» by what it is made of; `null` before the budget start. */
internal fun freeDetails(state: BudgetUiState.Ready): FreeDetails? {
    val free = state.free ?: return null
    val month = state.month
    val previous = month.minusMonth()
    val parts = freeSummary(free).associateBy { it.kind }
    // Said without incomes too: nothing came in, and that explains the sum.
    val income = parts[FreeKind.Income] ?: FreePart(FreeKind.Income, Money.zero(state.mainCurrency), emptyList())
    val incomes = "Доходы ${RuDates.genitive(month)}"
    val overspending = "Перерасход ${RuDates.genitive(previous)}"
    val lines = listOfNotNull(
        parts[FreeKind.Previous]?.let {
            val title = if (it.amount.amountMinor < 0) "Не хватало в ${RuDates.prepositional(previous)}" else carryTitle(month)
            DetailsLine(title, it.amount)
        },
        parts[FreeKind.Opening]?.let { DetailsLine("Начальные остатки", it.amount) },
        DetailsLine(incomes, income.amount),
        parts[FreeKind.FromSavings]?.let { DetailsLine(FROM_SAVINGS_TITLE, it.amount) },
        parts[FreeKind.TransfersOut]?.let { DetailsLine("Переводы вне бюджета", it.amount) },
        parts[FreeKind.Overspending]?.let { DetailsLine(overspending, it.amount) },
        parts[FreeKind.Allocated]?.let { DetailsLine("Распределено", it.amount) },
    ) + parts[FreeKind.SetAside]?.lines.orEmpty().filterIsInstance<BreakdownLine.FutureAllocationsLine>().map {
        val year = if (it.month.year == month.year) "" else " ${it.month.year}"
        DetailsLine("Отложено на ${RuDates.nominative(it.month)}$year", it.amount)
    } + listOfNotNull(parts[FreeKind.Other]?.let { DetailsLine("Другое", it.amount) })

    fun section(title: String, part: FreePart?, rows: (BreakdownLine) -> DetailsOperation?): DetailsSection? {
        val found = part?.lines.orEmpty().mapNotNull(rows)
        return if (part == null || found.isEmpty()) null else DetailsSection(title, part.amount, found)
    }
    fun operation(line: BreakdownLine): DetailsOperation? =
        (line as? BreakdownLine.OperationLine)?.let { DetailsOperation(it.operationId, operationRowUi(it, state)) }

    return FreeDetails(
        DetailsSum(lines, DetailsLine("Свободно", free.total, AmountSign.Auto)),
        listOfNotNull(
            section(incomes, parts[FreeKind.Income]) { line -> operation(line) },
            section(FROM_SAVINGS_TITLE, parts[FreeKind.FromSavings]) { line -> operation(line) },
            section("Переводы вне бюджета", parts[FreeKind.TransfersOut]) { line -> operation(line) },
            section("Начальные остатки", parts[FreeKind.Opening]) { line -> openingRow(line, state) },
            section(overspending, parts[FreeKind.Overspending]) { line -> overspentRow(line, state) },
        ),
    )
}

private fun openingRow(line: BreakdownLine, state: BudgetUiState.Ready): DetailsOperation? {
    val (accountId, caption) = when (line) {
        is BreakdownLine.OpeningBalanceLine -> line.accountId to "на 1 ${RuDates.genitive(state.month)} · старт бюджета"
        is BreakdownLine.AccountStartBalanceLine -> line.accountId to "${RuDates.dayMonthShort(line.date)} · новый счёт"
        else -> return null
    }
    return plainRow(
        state.names.accounts[accountId] ?: "Счёт", caption,
        OperationAvatar.Category("account_balance_wallet", CategoryColor.Graphite), line.amount,
    )
}

private fun overspentRow(line: BreakdownLine, state: BudgetUiState.Ready): DetailsOperation? {
    if (line !is BreakdownLine.OverspendingLine) return null
    val visual = state.names.visuals[line.categoryId]
    val avatar = visual?.let { OperationAvatar.Category(it.icon, it.color) }
        ?: OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
    return plainRow(state.names.categories[line.categoryId] ?: "Конверт", "", avatar, line.amount)
}

/** A row that is no operation: a balance or a minus, with its sign. */
private fun plainRow(title: String, subtitle: String, avatar: OperationAvatar, amount: Money) = DetailsOperation(
    null,
    OperationRowUi(title, subtitle, avatar, Money(abs(amount.amountMinor), amount.currency), if (amount.amountMinor < 0) AmountKind.Expense else AmountKind.Transfer),
)
