package app.moneta.feature.budget.ios

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.designsystem.text.overspentCount
import app.moneta.core.designsystem.text.uncategorizedCount
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeSection
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.envelopeSections
import app.moneta.feature.budget.state.monthSpent
import app.moneta.feature.budget.ui.expectedSubline
import app.moneta.feature.budget.ui.minusOf
import kotlinx.datetime.YearMonth

/** What the rows of the month do. */
internal class MonthActions(
    val open: (IosBudgetStep) -> Unit,
    val uncategorized: () -> Unit,
    val newExpense: (CategoryId) -> Unit,
    val toggleQuiet: () -> Unit,
    val start: (YearMonth) -> Unit,
    val addCategory: () -> Unit,
)

internal fun notStartedItems(state: BudgetUiState.NotConfigured, current: YearMonth, actions: MonthActions): List<BudgetItem> = listOf(
    if (state.missingMainCurrency) {
        BudgetItem.Empty("start", "donut_large", "Не выбрана основная валюта", null)
    } else {
        BudgetItem.Empty("start", "donut_large", "Бюджет ещё не начат", ButtonUi("Начать с ${RuDates.genitive(current)}", prominent = true) { actions.start(current) })
    },
)

/** The month from top to bottom: the free money, what needs attention, the totals, the envelopes by group. */
internal fun monthItems(state: BudgetUiState.Ready, current: YearMonth, quietOpen: Boolean, actions: MonthActions): List<BudgetItem> = buildList {
    val free = state.free?.total?.let(::FreeUi)
    if (free != null) {
        val assign = ButtonUi(if (free.short) "Уменьшить" else "Распределить") { actions.open(IosBudgetStep.Assign) }
        add(BudgetItem.Free("free", free.label, free.amount, free.short, assign) { actions.open(IosBudgetStep.Free) })
    } else {
        add(BudgetItem.Note("before", "Бюджет ведётся с ${RuDates.genitive(state.startMonth)} ${state.startMonth.year}"))
    }
    addAll(attention(state, current, actions))
    add(totals(state))
    val sections = envelopeSections(state.groups)
    addAll(sectionItems(sections.main, state, current, actions))
    if (sections.quietCount > 0) {
        add(BudgetItem.Toggle("quiet", countLabel(Words.QUIET, sections.quietCount), quietOpen, actions.toggleQuiet))
        if (quietOpen) addAll(sectionItems(sections.quiet, state, current, actions, quiet = true))
    }
    add(BudgetItem.Gap("gap-new", 22f))
    addAll(card(listOf("new-category" to newCategoryRow(actions.addCategory))))
    add(BudgetItem.Gap("end", 24f))
}

/** The last row of the envelope lists. */
internal fun newCategoryRow(onClick: () -> Unit) =
    LineUi("Новая категория", spoken = "Новая категория", sign = RowSign("add", tone = Tone.Tint), titleTone = Tone.Tint, onClick = onClick)

private fun attention(state: BudgetUiState.Ready, current: YearMonth, actions: MonthActions): List<BudgetItem> {
    val rows = buildList {
        if (state.overspent.isNotEmpty()) add("over" to overspentRow(state, actions))
        // They are the same on every month: they are sorted out from the current one.
        val loose = state.uncategorized?.takeIf { state.month == current }
        if (loose != null) {
            val title = uncategorizedCount(loose.count)
            val amount = (-loose.total).shown()
            add(
                "loose" to LineUi(
                    title, amount, phrase(title, amount), sign = RowSign("help", tone = Tone.Todo), chevron = true, onClick = actions.uncategorized,
                ),
            )
        }
        state.expected?.let { expected ->
            val amount = expected.total.shown(AmountSign.Plus)
            val open = { actions.open(IosBudgetStep.Expected) }
            val about = expectedSubline(expected)
            add("expected" to LineUi("Ожидается", amount, phrase("Ожидается до конца месяца", amount, about), about, sign = RowSign("event_repeat", tone = Tone.Quiet), onClick = open))
        }
        if (state.warnings.isNotEmpty()) {
            val codes = state.warnings.map { it.currency.value }.distinct().joinToString(", ")
            val note = "не учтено сумм: ${state.warnings.size}"
            add("rates" to LineUi("Нет курса $codes", spoken = phrase("Нет курса $codes", note), subtitle = note, sign = RowSign("warning", tone = Tone.Todo)))
        }
    }
    return card(rows)
}

private fun overspentRow(state: BudgetUiState.Ready, actions: MonthActions): LineUi {
    val total = state.overspent.map { minusOf(it, state.mainCurrency) }.sum(state.mainCurrency).shown()
    val single = state.overspent.singleOrNull()
    val sign = RowSign(MtIcons.WARNING, tone = Tone.Over)
    if (single == null) {
        val open = { actions.open(IosBudgetStep.Overspent) }
        val title = overspentCount(state.overspent.size)
        return LineUi(title, spoken = phrase(title, total), subtitle = total, sign = sign, subtitleTone = Tone.Over, button = RowAction("Покрыть", MtIcons.COVER, run = open), onClick = open)
    }
    val name = single.name
    val note = "${overspending(single)} $total"
    return LineUi(
        title = name,
        spoken = phrase(name, note),
        subtitle = note,
        sign = sign,
        subtitleTone = Tone.Over,
        button = RowAction("Покрыть", MtIcons.COVER) { actions.open(IosBudgetStep.move(single.categoryId)) },
        onClick = { actions.open(IosBudgetStep.envelope(single.categoryId)) },
    )
}

private fun totals(state: BudgetUiState.Ready): BudgetItem {
    val main = state.mainCurrency
    return BudgetItem.Totals(
        "totals",
        listOfNotNull(
            "Распределено" to state.envelopes.map { it.allocated.total }.sum(main).shown(),
            Words.SPENT to monthSpent(state.envelopes, main).shown(),
            ("Доступно" to state.envelopes.mapNotNull { it.available?.total }.sum(main).shown()).takeIf { !state.isBeforeStart },
        ),
    )
}

/** A group is a titled card; the categories without a group that follow one another share a card without a title. */
private fun sectionItems(
    sections: List<EnvelopeSection>,
    state: BudgetUiState.Ready,
    current: YearMonth,
    actions: MonthActions,
    quiet: Boolean = false,
): List<BudgetItem> = buildList {
    var plain = mutableListOf<EnvelopeUi>()
    fun flush() {
        if (plain.isEmpty()) return
        add(BudgetItem.Gap("gap-${plain.first().key}", 22f))
        addAll(card(plain.map { it.key to envelopeRow(it, state, current, actions) }))
        plain = mutableListOf()
    }
    sections.forEach { (group, envelopes) ->
        if (!group.hasSubcategories) {
            plain += envelopes
            return@forEach
        }
        flush()
        val total = group.available ?: (group.allocated - group.spent)
        val key = if (quiet) "quiet" else "group"
        add(BudgetItem.Header("$key-${group.categoryId.value}", group.name, total.shown().takeIf { !quiet }) { actions.open(IosBudgetStep.details(group.categoryId)) })
        addAll(card(envelopes.map { it.key to envelopeRow(it, state, current, actions) }))
    }
    flush()
}

private val EnvelopeUi.key: String get() = envelopeKey(categoryId)

internal fun envelopeKey(id: CategoryId): String = "env-${id.value}"

private fun envelopeRow(envelope: EnvelopeUi, state: BudgetUiState.Ready, current: YearMonth, actions: MonthActions): LineUi {
    val name = envelope.name
    val left = leftOf(envelope)
    // Before the start there is a plan, and no money to overspend.
    val over = left.amountMinor < 0 && !state.isBeforeStart
    val note = envelopeNote(envelope)
    val id = envelope.categoryId
    val details = RowAction("Подробнее", "info") { actions.open(IosBudgetStep.details(id)) }
    return LineUi(
        title = name,
        value = left.shown(),
        spoken = phrase(name, if (over) "перерасход ${(-left).shown()}" else "осталось ${left.shown()}", note),
        subtitle = note,
        sign = envelope.visual.sign(),
        valueTone = if (over) Tone.Over else if (left.isZero) Tone.Quiet else Tone.Plain,
        alarm = over,
        level = levelOf(envelope),
        actions = listOfNotNull(
            details,
            RowAction("Записать трату", "add") { actions.newExpense(id) }.takeIf { state.month == current && !envelope.archived },
            RowAction("Перевести", "swap_horiz") { actions.open(IosBudgetStep.move(id)) }.takeIf { state.canEdit && canMove(envelope) },
        ),
        onClick = if (state.canEdit) ({ actions.open(IosBudgetStep.envelope(id)) }) else details.run,
    )
}

/** «ждёт 10 900 ֏ · покрыто родителем 5 000 ֏». */
internal fun envelopeNote(envelope: EnvelopeUi): String {
    val covered = envelope.covered?.total
    return listOfNotNull(
        envelope.expected?.total?.takeIf { it.amountMinor > 0 }?.let { "ждёт ${it.shown()}" },
        covered?.takeIf { envelope.role == EnvelopeRole.Child && it.amountMinor > 0 }?.let { "покрыто родителем ${it.shown()}" },
        covered?.takeIf { it.amountMinor < 0 }?.let { "покрыли перерасход ${(-it).shown()}" },
    ).joinToString(" · ")
}

/** Before the budget start only the plan and the spending are known. */
internal fun leftOf(envelope: EnvelopeUi): Money = envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total)

/** What is left, of what the envelope had before the spending of the month. */
internal fun levelOf(envelope: EnvelopeUi): Float = levelOf(leftOf(envelope), envelope.activity.total)

fun levelOf(left: Money, activity: Money): Float {
    val had = (left - activity).amountMinor
    return if (had <= 0) 0f else (left.amountMinor.toFloat() / had).coerceIn(0f, 1f)
}

/** Money is not moved out of an archived envelope, it is returned; its overspending can be covered. */
internal fun canMove(envelope: EnvelopeUi): Boolean = !envelope.archived || leftOf(envelope).amountMinor < 0

/** The minus of a parent is its own, its subcategories have theirs. */
internal fun overspending(envelope: EnvelopeUi): String = if (envelope.role == EnvelopeRole.Pool) "перерасход напрямую" else "перерасход"
