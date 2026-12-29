package app.moneta.feature.budget.ios

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.FreeKind
import app.moneta.feature.budget.state.FreePart
import app.moneta.feature.budget.state.freeSummary
import app.moneta.feature.budget.state.isHiddenArchived
import app.moneta.feature.budget.state.isZero
import app.moneta.feature.budget.ui.FROM_SAVINGS_TITLE
import app.moneta.feature.budget.ui.OVERDUE_BADGE
import app.moneta.feature.budget.ui.RuDates
import app.moneta.feature.budget.ui.operationCaption
import app.moneta.feature.budget.ui.operationTitle
import app.moneta.feature.budget.ui.overspendingOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

private val transferSign = RowSign("arrow.left.arrow.right", CategoryColor.Blue)
private val debtSign = RowSign("person.2.fill", CategoryColor.Blue)

private fun figure(title: String, amount: Money, sign: AmountSign = AmountSign.Auto, tone: Tone = Tone.Quiet, subtitle: String = ""): LineUi {
    val value = amount.shown(sign)
    return LineUi(title, value, phrase(title, value, subtitle), subtitle, valueTone = tone)
}

private fun keyed(prefix: String, rows: List<LineUi>): List<BudgetItem> = card(rows.mapIndexed { index, row -> "$prefix-$index" to row })

/** «Из чего „Свободно“»: the parts that add up to it, then every income. */
internal fun freeItems(state: BudgetUiState.Ready): List<BudgetItem> {
    val total = state.free ?: return emptyList()
    val free = FreeUi(total.total)
    val parts = freeSummary(total).associateBy { it.kind }
    val previous = state.month.minusMonth()
    val main = state.mainCurrency
    // «Доходы» is there without incomes too: nothing came in, and that explains the sum.
    val income = parts[FreeKind.Income] ?: FreePart(FreeKind.Income, Money.zero(main), emptyList())
    val rows = listOfNotNull(
        parts[FreeKind.Previous]?.let {
            if (it.amount.amountMinor < 0) figure("Не хватало в ${RuDates.prepositional(previous)}", it.amount, tone = Tone.Over)
            else figure("Осталось с ${RuDates.genitive(previous)}", it.amount, AmountSign.Explicit)
        },
        parts[FreeKind.Opening]?.let { figure("Начальные остатки", it.amount, AmountSign.Explicit) },
        parts[FreeKind.Overspending]?.let { figure("Перерасход ${RuDates.genitive(previous)}", it.amount, tone = Tone.Over) },
        figure("Доходы", income.amount, AmountSign.Explicit),
        parts[FreeKind.FromSavings]?.let { figure(FROM_SAVINGS_TITLE, it.amount, AmountSign.Explicit) },
        parts[FreeKind.Allocated]?.let { figure("Распределено", it.amount) },
        parts[FreeKind.TransfersOut]?.let { figure("Переводы вне бюджета", it.amount) },
        parts[FreeKind.Other]?.let { figure("Другое", it.amount, AmountSign.Explicit) },
    ) + parts[FreeKind.SetAside]?.lines.orEmpty().filterIsInstance<BreakdownLine.FutureAllocationsLine>().map {
        figure("Отложено на ${monthName(it.month, state.month)}", it.amount)
    }
    return buildList {
        add(BudgetItem.Hero("hero", null, free.amount, free.short, null))
        addAll(keyed("part", rows))
        listOf("Доходы" to income, FROM_SAVINGS_TITLE to parts[FreeKind.FromSavings]).forEach { (title, part) ->
            val lines = part?.lines.orEmpty().filterIsInstance<BreakdownLine.OperationLine>()
            if (lines.isEmpty()) return@forEach
            add(BudgetItem.Header("header-$title", title, part!!.amount.shown(AmountSign.Plus)))
            addAll(
                card(
                    lines.sortedByDescending { it.date }.map { line ->
                        "in-${line.operationId.value}" to operationRow(line, state, operationTitle(line, state.names, incoming = true), incomeSign(line), onClick = null)
                    },
                ),
            )
        }
        add(BudgetItem.Gap("end", 24f))
    }
}

private fun incomeSign(line: BreakdownLine.OperationLine): RowSign = when (line.kind) {
    OperationKind.TRANSFER -> transferSign
    OperationKind.DEBT -> debtSign
    else -> RowSign("banknote.fill", CategoryColor.entries.first())
}

private fun operationRow(line: BreakdownLine.OperationLine, state: BudgetUiState.Ready, title: String, sign: RowSign, onClick: (() -> Unit)?): LineUi {
    val value = line.amount.shown(AmountSign.Explicit)
    val caption = operationCaption(line, state.names)
    return LineUi(
        title = title,
        value = value,
        spoken = phrase(title, value, caption),
        subtitle = caption,
        sign = sign,
        valueTone = if (line.amount.amountMinor > 0) Tone.Income else Tone.Plain,
        onClick = onClick,
    )
}

/** The name of [month]; with the year when it is not the year of [shown]. */
internal fun monthName(month: YearMonth, shown: YearMonth): String = RuDates.nominative(month) + if (month.year == shown.year) "" else " ${month.year}"

/** The envelopes below zero: a touch covers one. */
internal fun overspentItems(state: BudgetUiState.Ready, open: (IosBudgetStep) -> Unit): List<BudgetItem> = card(
    state.overspent.map { envelope ->
        val name = envelopeName(envelope)
        val left = leftOf(envelope)
        "over-${envelope.categoryId.value}" to LineUi(
            title = name,
            value = left.shown(),
            spoken = phrase(name, "перерасход ${(-left).shown()}"),
            subtitle = envelope.groupName.orEmpty().takeIf { envelope.role == EnvelopeRole.Child }.orEmpty(),
            sign = envelope.visual.sign(),
            valueTone = Tone.Over,
            alarm = true,
            chevron = true,
            onClick = { open(IosBudgetStep.move(envelope.categoryId)) },
        )
    },
)

/** The incomes expected up to the end of the month. */
internal fun expectedItems(state: BudgetUiState.Ready, actions: DetailsActions): List<BudgetItem> {
    val expected = state.expected ?: return emptyList()
    val rows = expected.rows.mapIndexed { index, row ->
        val value = formatAmount(row.amount, AmountSign.Plus)
        val badge = if (row.overdue) "$OVERDUE_BADGE, ${RuDates.shortDate(row.date)}" else RuDates.shortDate(row.date)
        val subtitle = listOf(badge, row.subtitle).filter { it.isNotEmpty() }.joinToString(" · ")
        val rule = row.recurringId
        val operation = row.operationId
        "expected-$index" to LineUi(
            title = row.title,
            value = value,
            spoken = phrase(row.title, value, subtitle),
            subtitle = subtitle,
            sign = RowSign(sfSymbolOf(row.icon), CategoryColor.entries.first()),
            subtitleTone = if (row.overdue) Tone.Todo else Tone.Quiet,
            valueTone = Tone.Income,
            onClick = when {
                rule != null -> ({ actions.payment(rule.value.toString(), row.date) })
                operation != null -> ({ actions.operation(operation.value.toString()) })
                else -> null
            },
        )
    }
    return listOf(BudgetItem.Hero("hero", null, expected.total.shown(AmountSign.Plus), over = false, level = null)) + card(rows) + BudgetItem.Gap("end", 24f)
}

/** What a breakdown opens. [inSheet] — it lies over a form: there it only shows. */
internal class DetailsActions(
    val inSheet: Boolean,
    val open: (IosBudgetStep) -> Unit,
    val operation: (String) -> Unit,
    val payment: (String, LocalDate) -> Unit,
    val release: (EnvelopeUi) -> Unit,
)

/** One envelope or a whole group: what is left, of what, what is awaited and what was spent; empty when it is gone. */
internal fun detailsItems(state: BudgetUiState.Ready, id: CategoryId, current: YearMonth, actions: DetailsActions): List<BudgetItem> {
    val group = state.groups.firstOrNull { it.categoryId == id && it.hasSubcategories }
    val own = state.envelopes.firstOrNull { it.categoryId == id }
    if (group == null && own == null) return emptyList()
    val children = if (group == null) emptyList() else state.envelopes.filter { it.parentId == id && !it.isHiddenArchived() }.sortedBy { it.name.lowercase() }
    val members = listOfNotNull(own) + children
    val main = state.mainCurrency
    val left = if (group != null) group.available ?: (group.allocated - group.spent) else leftOf(own!!)
    // Before the start there is a plan, and no money to overspend.
    val over = left.amountMinor < 0 && !state.isBeforeStart
    return buildList {
        val label = when {
            state.isBeforeStart -> "Осталось по плану"
            over -> "Перерасход"
            else -> "Осталось на ${RuDates.nominative(state.month)}"
        }
        add(BudgetItem.Hero("hero", label, (if (over) -left else left).shown(), over, levelOf(left, members.map { it.activity.total }.sum(main))))
        if (!actions.inSheet && state.canEdit && own != null) {
            // The return works on the current month, whatever month is shown.
            val buttons = buttons(own, group, canRelease = state.month >= maxOf(current, state.startMonth), actions)
            if (buttons.isNotEmpty()) add(BudgetItem.Buttons("buttons", buttons))
        }
        if (group != null) {
            addAll(card(groupRows(own, children, state.isBeforeStart, actions)))
            if (own != null && !own.isZero()) add(BudgetItem.Header("own", OWN_MONEY, leftOf(own).shown()))
        }
        if (own != null && (group == null || !own.isZero())) addAll(keyed("figure", figures(own, state)))
        addAll(awaited(members, state, current, actions))
        addAll(operations(members, state, grouped = group != null, actions))
        add(BudgetItem.Gap("end", 24f))
    }
}

private fun buttons(own: EnvelopeUi, group: EnvelopeGroupUi?, canRelease: Boolean, actions: DetailsActions): List<ButtonUi> {
    val id = own.categoryId
    val short = leftOf(own).amountMinor < 0 || (group != null && !group.uncoveredTotal.isZero)
    val move = ButtonUi(if (short) "Покрыть" else "Перевести", prominent = short) { actions.open(IosBudgetStep.move(id)) }
    if (own.archived) {
        // Nothing new is put into an archived envelope: what is left goes back.
        return when {
            short -> listOf(move)
            canRelease && leftOf(own).amountMinor > 0 -> listOf(ButtonUi("Вернуть в «Свободно»") { actions.release(own) })
            else -> emptyList()
        }
    }
    return listOf(move, ButtonUi("Изменить сумму") { actions.open(IosBudgetStep.envelope(id)) })
}

private fun groupRows(own: EnvelopeUi?, children: List<EnvelopeUi>, planOnly: Boolean, actions: DetailsActions): List<Pair<String, LineUi>> {
    fun row(envelope: EnvelopeUi, name: String, onClick: (() -> Unit)?): Pair<String, LineUi> {
        val left = leftOf(envelope)
        val over = left.amountMinor < 0 && !planOnly
        val note = envelopeNote(envelope)
        return "member-${envelope.categoryId.value}" to LineUi(
            title = name,
            value = left.shown(),
            spoken = phrase(name, if (over) "перерасход ${(-left).shown()}" else "осталось ${left.shown()}", note),
            subtitle = note,
            sign = envelope.visual.sign(),
            valueTone = if (over) Tone.Over else Tone.Quiet,
            alarm = over,
            chevron = onClick != null,
            onClick = onClick,
        )
    }
    return listOfNotNull(own?.takeIf { !it.isZero() }?.let { row(it, OWN_MONEY, null) }) +
        children.map { child -> row(child, child.name) { actions.open(IosBudgetStep.details(child.categoryId)) } }
}

private fun figures(envelope: EnvelopeUi, state: BudgetUiState.Ready): List<LineUi> {
    val main = state.mainCurrency
    val previous = RuDates.genitive(state.month.minusMonth())
    val amounts = envelope.activity.lines.map { it.amount }
    val refunds = amounts.filter { it.amountMinor > 0 }.sum(main)
    val covered = envelope.covered?.lines.orEmpty()
    return listOfNotNull(
        envelope.carryover?.let { figure("Перенос", it.total) },
        overspendingOf(state, envelope.categoryId)?.let { figure("Перерасход $previous", it.amount, subtitle = "списан из «Свободно»") },
        figure("Распределено", envelope.allocated.total, AmountSign.Explicit),
        figure("Расход", amounts.filter { it.amountMinor < 0 }.sum(main)),
        refunds.takeIf { !it.isZero }?.let { figure("Возвраты", it, AmountSign.Plus, Tone.Income) },
        covered.filterIsInstance<BreakdownLine.CoveredFromGroupLine>().map { it.amount }.sum(main).takeIf { !it.isZero }
            ?.let { figure("Покрыто группой", it, AmountSign.Plus, subtitle = envelope.groupName.orEmpty()) },
    ) + covered.filterIsInstance<BreakdownLine.CoveredChildLine>().map {
        figure("Покрыли перерасход", it.amount, subtitle = state.names.categories[it.childId].orEmpty())
    }
}

private fun awaited(members: List<EnvelopeUi>, state: BudgetUiState.Ready, current: YearMonth, actions: DetailsActions): List<BudgetItem> {
    val lines = members.flatMap { envelope -> envelope.expected?.lines.orEmpty().filterIsInstance<BreakdownLine.ExpectedRecurringLine>().map { envelope to it } }
        .sortedBy { (_, line) -> line.date }
    if (lines.isEmpty()) return emptyList()
    val rows = lines.map { (envelope, line) ->
        val rule = state.names.recurring[line.recurringOperationId]
        val title = rule?.payee ?: rule?.comment ?: envelope.name
        val value = (-line.original).shown()
        val date = RuDates.shortDate(line.date)
        val caption = listOfNotNull(date, rule?.accountId?.let(state.names.accounts::get)).joinToString(" · ")
        "wait-${line.recurringOperationId.value}-${line.date}" to LineUi(
            title = title,
            value = value,
            spoken = phrase(title, value, caption),
            subtitle = caption,
            sign = envelope.visual.sign(),
            onClick = if (actions.inSheet || state.month != current) null else ({ actions.payment(line.recurringOperationId.value.toString(), line.date) }),
        )
    }
    val total = lines.map { (_, line) -> line.amount }.sum(state.mainCurrency)
    return listOf<BudgetItem>(BudgetItem.Header("wait", "Ожидается", (-total).shown())) + card(rows)
}

private fun operations(members: List<EnvelopeUi>, state: BudgetUiState.Ready, grouped: Boolean, actions: DetailsActions): List<BudgetItem> {
    val lines = members.flatMap { envelope -> envelope.activity.lines.filterIsInstance<BreakdownLine.OperationLine>().map { envelope to it } }
        .sortedByDescending { (_, line) -> line.date }
    if (lines.isEmpty()) return emptyList()
    val rows = lines.map { (envelope, line) ->
        val refund = line.amount.amountMinor > 0
        val title = operationTitle(line, state.names, incoming = refund, refund = refund)
        val sign = when (line.kind) {
            OperationKind.TRANSFER -> transferSign
            OperationKind.DEBT -> debtSign
            else -> envelope.visual.sign()
        }
        val id = line.operationId.value.toString()
        val row = operationRow(line, state, title, sign, if (actions.inSheet) null else ({ actions.operation(id) }))
        // In a group the sign tells the envelope; VoiceOver has to be told.
        val name = if (envelope.role == EnvelopeRole.Pool) OWN_MONEY else envelope.name
        "op-$id" to if (grouped && title != name) row.copy(spoken = phrase(title, row.value, name, row.subtitle)) else row
    }
    return listOf<BudgetItem>(BudgetItem.Header("operations", "Операции", null)) + card(rows)
}
