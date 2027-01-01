package app.moneta.feature.budget.ios

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeSection
import app.moneta.feature.budget.state.MoveIntent
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.envelopeSections
import app.moneta.feature.budget.state.monthSpent
import app.moneta.feature.budget.ui.CHOOSE_CURRENCY
import app.moneta.feature.budget.ui.EXPECTED_TITLE
import app.moneta.feature.budget.ui.NOT_STARTED_TITLE
import app.moneta.feature.budget.ui.NO_MAIN_CURRENCY_TITLE
import app.moneta.feature.budget.ui.beforeStartText
import app.moneta.feature.budget.ui.envelopeCaption
import app.moneta.feature.budget.ui.envelopeData
import app.moneta.feature.budget.ui.expectedSubline
import app.moneta.feature.budget.ui.groupCaption
import app.moneta.feature.budget.ui.groupData
import app.moneta.feature.budget.ui.leftOf
import app.moneta.feature.budget.ui.minusOf
import app.moneta.feature.budget.ui.noRateNote
import app.moneta.feature.budget.ui.noRateTitle
import app.moneta.feature.budget.ui.overspentSubtitle
import app.moneta.feature.budget.ui.overspentTitle
import app.moneta.feature.budget.ui.startText
import app.moneta.feature.budget.ui.uncategorizedTitle
import kotlinx.datetime.YearMonth

/** What the rows of the month do. */
internal class MonthActions(
    val open: (IosBudgetStep) -> Unit,
    val uncategorized: () -> Unit,
    val newExpense: (CategoryId) -> Unit,
    val toggleQuiet: () -> Unit,
    val start: (YearMonth) -> Unit,
    val addCategory: () -> Unit,
    val toggleGroup: (CategoryId) -> Unit,
    val editCategories: () -> Unit,
    val chooseCurrency: () -> Unit,
)

internal fun notStartedItems(state: BudgetUiState.NotConfigured, current: YearMonth, actions: MonthActions): List<BudgetItem> = listOf(
    if (state.missingMainCurrency) {
        BudgetItem.Empty("start", "donut_large", NO_MAIN_CURRENCY_TITLE, ButtonUi(CHOOSE_CURRENCY, prominent = true, actions.chooseCurrency))
    } else {
        BudgetItem.Empty("start", "donut_large", NOT_STARTED_TITLE, ButtonUi(startText(current), prominent = true) { actions.start(current) })
    },
)

/** The month from top to bottom: the free money, what needs attention, the totals, the envelopes by group. */
internal fun monthItems(
    state: BudgetUiState.Ready,
    current: YearMonth,
    quietOpen: Boolean,
    collapsed: Set<CategoryId>,
    actions: MonthActions,
): List<BudgetItem> = buildList {
    val free = state.free?.total
    if (free != null) {
        add(BudgetItem.Free("free", free, freeAction(free, actions)) { actions.open(IosBudgetStep.Free) })
    } else {
        add(BudgetItem.Note("before", beforeStartText(state.startMonth)))
    }
    plates(state, actions).forEach {
        add(BudgetItem.Gap("gap-${it.key}", PLATE_GAP))
        add(it)
    }
    val expected = state.expected
    if (free != null && expected != null) {
        add(BudgetItem.Gap("gap-expected", CARD_GAP))
        add(BudgetItem.Expected("expected", expected) { actions.open(IosBudgetStep.Expected) })
    }
    add(totals(state))
    val sections = envelopeSections(state.groups)
    addAll(mainItems(sections.main, state, current, collapsed, actions))
    if (sections.quietCount > 0) {
        add(BudgetItem.Toggle("quiet", countLabel(Words.QUIET, sections.quietCount), quietOpen, actions.toggleQuiet))
        if (quietOpen) addAll(quietItems(sections.quiet, state, current, actions))
    }
    add(BudgetItem.Gap("gap-links", CARD_GAP))
    add(BudgetItem.Link("new-category", "add", "Новая категория", RowPlace.of(0, 2), actions.addCategory))
    add(BudgetItem.Link("edit-categories", "edit", "Изменить категории", RowPlace.of(1, 2), actions.editCategories))
    add(BudgetItem.Gap("end", 24f))
}

/** The last row of the envelope lists of «Распределить». */
internal fun newCategoryRow(onClick: () -> Unit) =
    LineUi("Новая категория", spoken = "Новая категория", sign = RowSign("add", tone = Tone.Tint), titleTone = Tone.Tint, onClick = onClick)

private const val PLATE_GAP = 8f
private const val CARD_GAP = 12f

/** «Распределить» while there is money to give out, «Уменьшить суммы» when more is given than there is. */
private fun freeAction(free: Money, actions: MonthActions): ButtonUi? {
    val assign = { actions.open(IosBudgetStep.Assign) }
    return when {
        free.amountMinor > 0 -> ButtonUi("Распределить", prominent = true, assign)
        free.amountMinor < 0 -> ButtonUi("Уменьшить суммы", run = assign)
        else -> null
    }
}

private fun plates(state: BudgetUiState.Ready, actions: MonthActions): List<BudgetItem.Alert> = buildList {
    if (state.overspent.isNotEmpty()) add(overspentPlate(state, actions))
    state.uncategorized?.let {
        val title = uncategorizedTitle(it)
        add(
            BudgetItem.Alert(
                "loose", title, null, over = false, icon = MtIcons.UNCATEGORIZED, spoken = phrase(title),
                singleLine = true, onClick = actions.uncategorized,
            ),
        )
    }
    if (state.warnings.isNotEmpty()) {
        val title = noRateTitle(state.warnings)
        val note = noRateNote(state.warnings)
        add(BudgetItem.Alert("rates", title, note, over = false, icon = MtIcons.WARNING, spoken = phrase(title, note)))
    }
}

/** With one envelope the button moves money to it and the plate opens it; with several both open their list. */
private fun overspentPlate(state: BudgetUiState.Ready, actions: MonthActions): BudgetItem.Alert {
    val title = overspentTitle(state.overspent.map { minusOf(it, state.mainCurrency) }.sum(state.mainCurrency))
    val note = overspentSubtitle(state.overspent.size)
    val single = state.overspent.singleOrNull()
    val list = { actions.open(IosBudgetStep.Overspent) }
    val cover = if (single == null) list else ({ actions.open(IosBudgetStep.move(single.categoryId, MoveIntent.Cover)) })
    val open = if (single == null) list else ({ actions.open(IosBudgetStep.details(single.categoryId)) })
    return BudgetItem.Alert(
        "over", title, note, over = true, icon = MtIcons.WARNING, spoken = phrase(title, note),
        button = RowAction("Покрыть", MtIcons.COVER, run = cover), onClick = open,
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

/** A group is a card with its own row first; a category without a group has a card of its own. */
private fun mainItems(
    sections: List<EnvelopeSection>,
    state: BudgetUiState.Ready,
    current: YearMonth,
    collapsed: Set<CategoryId>,
    actions: MonthActions,
): List<BudgetItem> = buildList {
    sections.forEach { (group, envelopes) ->
        if (!group.hasSubcategories) {
            envelopes.forEach {
                add(BudgetItem.Gap("gap-${it.key}", CARD_GAP))
                add(envelopeItem(it, state, current, EnvelopeKind.Plain, RowPlace.Single, envelopeCaption(it, state.month), actions))
            }
            return@forEach
        }
        val folded = group.categoryId in collapsed
        val shown = if (folded) emptyList() else envelopes
        add(BudgetItem.Gap("gap-group-${group.categoryId.value}", CARD_GAP))
        val expanded = (!folded).takeIf { envelopes.isNotEmpty() }
        add(groupItem(group, state, folded, RowPlace.of(0, shown.size + 1), expanded, actions))
        shown.forEachIndexed { index, envelope ->
            val place = RowPlace.of(index + 1, shown.size + 1)
            add(envelopeItem(envelope, state, current, EnvelopeKind.Child, place, envelopeCaption(envelope, state.month), actions))
        }
    }
}

/** «Без движения»: one card of flat rows, a subcategory says its group; a group without subcategories to show is a row. */
private fun quietItems(
    sections: List<EnvelopeSection>,
    state: BudgetUiState.Ready,
    current: YearMonth,
    actions: MonthActions,
): List<BudgetItem> {
    val rows = sections.flatMap { (group, envelopes) ->
        if (envelopes.isEmpty()) {
            listOf<(RowPlace) -> BudgetItem>({ place -> groupItem(group, state, collapsed = true, place, expanded = null, actions) })
        } else {
            envelopes.map { envelope ->
                val caption = if (group.hasSubcategories) group.name else envelopeCaption(envelope, state.month)
                val row: (RowPlace) -> BudgetItem = { place -> envelopeItem(envelope, state, current, EnvelopeKind.Plain, place, caption, actions) }
                row
            }
        }
    }
    return rows.mapIndexed { index, row -> row(RowPlace.of(index, rows.size)) }
}

private val EnvelopeUi.key: String get() = envelopeKey(categoryId)

internal fun envelopeKey(id: CategoryId): String = "env-${id.value}"

private fun groupItem(
    group: EnvelopeGroupUi,
    state: BudgetUiState.Ready,
    collapsed: Boolean,
    place: RowPlace,
    expanded: Boolean?,
    actions: MonthActions,
): BudgetItem.Envelope {
    val row = groupData(group, groupCaption(group, state.month), collapsed)
    val open = { actions.open(IosBudgetStep.details(group.categoryId)) }
    val toggle = { actions.toggleGroup(group.categoryId) }
    return BudgetItem.Envelope(
        "group-${group.categoryId.value}", row, EnvelopeKind.Group, place, chevron = true, expanded = expanded,
        spoken = spokenEnvelope(row.title, row.amount, state, row.caption, row.note?.text),
        actions = listOfNotNull(
            expanded?.let {
                RowAction(if (it) "Свернуть подкатегории" else "Показать подкатегории", if (it) "expand_less" else "expand_more", run = toggle)
            },
        ),
        onToggle = toggle,
        onClick = open,
    )
}

private fun envelopeItem(
    envelope: EnvelopeUi,
    state: BudgetUiState.Ready,
    current: YearMonth,
    kind: EnvelopeKind,
    place: RowPlace,
    caption: String,
    actions: MonthActions,
): BudgetItem.Envelope {
    val row = envelopeData(envelope, caption)
    val id = envelope.categoryId
    val details = RowAction("Подробнее", "info") { actions.open(IosBudgetStep.details(id)) }
    return BudgetItem.Envelope(
        envelope.key, row, kind, place, chevron = !state.canEdit, expanded = null,
        spoken = spokenEnvelope(row.title, row.amount, state, row.caption, row.note?.text),
        actions = listOfNotNull(
            details,
            RowAction("Записать трату", "add") { actions.newExpense(id) }.takeIf { state.month == current && !envelope.archived },
            RowAction("Перевести", "swap_horiz") { actions.open(IosBudgetStep.move(id, moveIntent(envelope))) }.takeIf { state.canEdit && canMove(envelope) },
        ),
        onToggle = {},
        onClick = if (state.canEdit) ({ actions.open(IosBudgetStep.envelope(id)) }) else details.run,
    )
}

/** The whole of a row in one phrase; before the start there is a plan, and no money to overspend. */
private fun spokenEnvelope(name: String, left: Money, state: BudgetUiState.Ready, caption: String, note: String?): String {
    val over = left.amountMinor < 0 && !state.isBeforeStart
    return phrase(name, if (over) "перерасход ${(-left).shown()}" else "осталось ${left.shown()}", caption, note)
}

/** Money is not moved out of an archived envelope, it is returned; its overspending can be covered. */
internal fun canMove(envelope: EnvelopeUi): Boolean = !envelope.archived || leftOf(envelope).amountMinor < 0

/** «Перевести» of an envelope in the red covers it; else the envelope is where the money comes from. */
internal fun moveIntent(envelope: EnvelopeUi): MoveIntent = if (leftOf(envelope).amountMinor < 0) MoveIntent.Cover else MoveIntent.Give
