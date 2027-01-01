package app.moneta.feature.budget.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.content.SumLine
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.DetailAction
import app.moneta.feature.budget.state.DetailActionKind
import app.moneta.feature.budget.state.DetailsOperation
import app.moneta.feature.budget.state.DetailsSum
import app.moneta.feature.budget.state.MoveIntent
import app.moneta.feature.budget.state.detailsOf
import app.moneta.feature.budget.state.freeDetails
import app.moneta.feature.budget.ui.SUBCATEGORIES
import app.moneta.feature.budget.ui.actionText
import app.moneta.feature.budget.ui.coverAllText
import app.moneta.feature.budget.ui.expectedRow
import app.moneta.feature.budget.ui.expectedSheetTitle
import app.moneta.feature.budget.ui.minusOf
import app.moneta.feature.budget.ui.operationsTitle
import app.moneta.feature.budget.ui.overspentData
import app.moneta.feature.budget.ui.overspentHint
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** What a card opens and does. [overAmount] — it lies over the amount of its envelope, so it does not offer to change it. */
internal class DetailsActions(
    val overAmount: Boolean,
    val open: (IosBudgetStep) -> Unit,
    val operation: (String) -> Unit,
    val payment: (String, LocalDate) -> Unit,
    val release: (CategoryId, String) -> Unit,
)

/** One envelope or a whole group: what is left, of what, what can be done, what is awaited and what was spent. */
internal fun detailsItems(state: BudgetUiState.Ready, id: CategoryId, current: YearMonth, actions: DetailsActions): List<BudgetItem> {
    val details = detailsOf(state, id, current, overAmount = actions.overAmount) ?: return emptyList()
    return buildList {
        val tone = when {
            details.amount.amountMinor > 0 -> Tone.Good
            details.amount.amountMinor < 0 -> Tone.Over
            else -> Tone.Quiet
        }
        add(BudgetItem.Hero("hero", details.subtitle, details.amount.shown(), tone))
        add(sumsItem("sums", details.sum))
        details.warning?.let {
            add(BudgetItem.Gap("gap-warning", CARD_GAP))
            add(BudgetItem.Alert("warning", it, null, over = true, icon = "error", spoken = phrase(it)))
        }
        details.note?.let { add(BudgetItem.Noted("note", it)) }
        val main = details.actions.firstOrNull { it.kind == DetailActionKind.CoverFromFree }
        main?.let {
            add(BudgetItem.Gap("gap-main", CARD_GAP))
            add(BudgetItem.Buttons("main", listOf(ButtonUi(actionText(it), prominent = true, run = runner(it, id, details.title, actions)))))
        }
        val rest = details.actions - listOfNotNull(main).toSet()
        if (rest.isNotEmpty()) {
            if (main == null) add(BudgetItem.Gap("gap-actions", CARD_GAP))
            rest.forEachIndexed { index, action ->
                add(
                    BudgetItem.Link(
                        "action-${action.kind}", null, actionText(action), RowPlace.of(index, rest.size),
                        runner(action, id, details.title, actions),
                    ),
                )
            }
        }
        if (details.planned.isNotEmpty()) {
            add(
                BudgetItem.Header(
                    "planned-header", expectedSheetTitle(state.month), formatAmount(-details.plannedTotal, AmountSign.Auto), planned = true,
                ),
            )
            details.planned.forEachIndexed { index, planned ->
                // A payment is posted from the month it is awaited in.
                val post = { actions.payment(planned.recurringId.value.toString(), planned.date) }
                add(
                    BudgetItem.Planned(
                        "planned-${planned.recurringId.value}-${planned.date}", planned.row, RowPlace.of(index, details.planned.size),
                        post.takeIf { state.month == current },
                    ),
                )
            }
        }
        details.shortage?.let { add(BudgetItem.Noted("shortage", it)) }
        if (details.children.isNotEmpty()) {
            add(BudgetItem.Header("children", SUBCATEGORIES, null))
            details.children.forEachIndexed { index, (child, row) ->
                val open = { actions.open(IosBudgetStep.details(child)) }
                add(
                    BudgetItem.Envelope(
                        "member-${child.value}", row, EnvelopeKind.Plain, RowPlace.of(index, details.children.size), chevron = true,
                        expanded = null, spoken = phrase(row.title, row.amount.shown(), row.caption, row.note?.text), actions = emptyList(),
                        onToggle = {}, onClick = open,
                    ),
                )
            }
        }
        if (details.operations.isNotEmpty()) {
            add(BudgetItem.Header("operations", operationsTitle(details.operations.size, state.month), null))
            addAll(operationItems("op", details.operations, actions.operation))
        }
        add(BudgetItem.Gap("end", 24f))
    }
}

private fun runner(action: DetailAction, id: CategoryId, name: String, actions: DetailsActions): () -> Unit = {
    when (action.kind) {
        DetailActionKind.CoverFromFree -> actions.open(IosBudgetStep.move(id, MoveIntent.Cover, fromFree = true))
        DetailActionKind.Take -> actions.open(IosBudgetStep.move(id, MoveIntent.Take))
        DetailActionKind.Give -> actions.open(IosBudgetStep.move(id, MoveIntent.Give))
        DetailActionKind.Edit -> actions.open(IosBudgetStep.envelope(id))
        DetailActionKind.ReturnRest -> actions.release(id, name)
    }
}

/** «Из чего „Свободно“»: what it is made of, then the rows behind the lines. */
internal fun freeItems(state: BudgetUiState.Ready, operation: (String) -> Unit): List<BudgetItem> {
    val details = freeDetails(state) ?: return emptyList()
    val total = details.sum.total.amount
    return buildList {
        add(BudgetItem.Hero("hero", null, total.shown(), if (total.amountMinor < 0) Tone.Over else Tone.Plain))
        add(sumsItem("sums", details.sum))
        details.sections.forEach { section ->
            add(BudgetItem.Header("header-${section.title}", section.title, section.total.shown(AmountSign.Explicit)))
            addAll(operationItems(section.title, section.rows, operation))
        }
        add(BudgetItem.Gap("end", 24f))
    }
}

/** The envelopes below zero: a touch covers one, the button all of them. */
internal fun overspentItems(state: BudgetUiState.Ready, open: (IosBudgetStep) -> Unit, coverAll: () -> Unit): List<BudgetItem> = buildList {
    add(BudgetItem.Note("hint", overspentHint(state.month)))
    state.overspent.forEachIndexed { index, envelope ->
        val row = overspentData(envelope, state.month)
        add(
            BudgetItem.Envelope(
                "over-${envelope.categoryId.value}", row, EnvelopeKind.Plain, RowPlace.of(index, state.overspent.size), chevron = true,
                expanded = null, spoken = phrase(row.title, "перерасход ${(-row.amount).shown()}", row.caption), actions = emptyList(),
                onToggle = {}, onClick = { open(IosBudgetStep.move(envelope.categoryId, MoveIntent.Cover)) },
            ),
        )
    }
    val total = state.overspent.map { minusOf(it, state.mainCurrency) }.sum(state.mainCurrency)
    add(BudgetItem.Gap("gap-all", 16f))
    add(BudgetItem.Buttons("all", listOf(ButtonUi(coverAllText(total), prominent = true, run = coverAll))))
}

/** The incomes expected up to the end of the month. */
internal fun expectedItems(state: BudgetUiState.Ready, actions: DetailsActions): List<BudgetItem> {
    val expected = state.expected ?: return emptyList()
    val rows = expected.rows.mapIndexed { index, row ->
        val rule = row.recurringId
        val operation = row.operationId
        BudgetItem.Planned(
            "expected-$index", expectedRow(row), RowPlace.of(index, expected.rows.size),
            when {
                rule != null -> ({ actions.payment(rule.value.toString(), row.date) })
                operation != null -> ({ actions.operation(operation.value.toString()) })
                else -> null
            },
        )
    }
    val total = SumLine("Ожидается", expected.total.shown(AmountSign.Plus))
    return rows + BudgetItem.Gap("gap-total", CARD_GAP) + BudgetItem.Sums("total", emptyList(), total, planned = true) +
        BudgetItem.Gap("end", 24f)
}

private const val CARD_GAP = 12f

private fun sumsItem(key: String, sum: DetailsSum): BudgetItem = BudgetItem.Sums(
    key,
    sum.lines.map { SumLine(it.title, it.amount.shown(it.sign), it.caption) },
    SumLine(sum.total.title, sum.total.amount.shown(sum.total.sign)),
    over = sum.total.amount.amountMinor < 0,
)

private fun operationItems(prefix: String, rows: List<DetailsOperation>, open: ((String) -> Unit)?): List<BudgetItem> =
    rows.mapIndexed { index, operation ->
        val id = operation.operationId?.value?.toString()
        BudgetItem.Operation(
            "$prefix-${id ?: index}", operation.row, RowPlace.of(index, rows.size),
            if (id == null || open == null) null else ({ open(id) }),
        )
    }

/** A row of money in one phrase. */
internal fun OperationRowUi.spoken(): String = phrase(
    title,
    amount.shown(if (amountKind == AmountKind.Expense) AmountSign.Minus else if (amountKind == AmountKind.Income) AmountSign.Plus else AmountSign.None),
    "возврат".takeIf { mark == OperationMark.Refund },
    "регулярная".takeIf { mark == OperationMark.Recurring },
    subtitle,
    tags.joinToString(", ") { it.name },
    "сверено с выпиской".takeIf { reconciled },
)

internal fun PlannedRowUiContent.spoken(): String = phrase(title, Money(amount.amountMinor, amount.currency).shown(), badge, subtitle)
