package app.moneta.feature.budget.ui

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.OperationNote
import app.moneta.feature.budget.state.BudgetNames
import app.moneta.feature.budget.state.MoveWarning
import app.moneta.feature.budget.state.FreeEffect
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.budget.BudgetWarning
import app.moneta.core.designsystem.content.EnvelopeNote
import app.moneta.core.designsystem.content.EnvelopeNoteKind
import app.moneta.core.designsystem.content.EnvelopeRowUi
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.roundToWholeUnits
import app.moneta.core.designsystem.format.ruCount
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.uncategorizedTitle
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.CardPart
import app.moneta.feature.budget.state.DetailAction
import app.moneta.feature.budget.state.DetailActionKind
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.ExpectedIncomeUi
import app.moneta.feature.budget.state.ExpectedRowUi
import app.moneta.feature.budget.state.PartKind
import app.moneta.feature.budget.state.UncategorizedUi
import kotlinx.datetime.LocalDate
import app.moneta.feature.budget.state.monthSpent
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth

/** Said instead of a name under the own money of a group. */
internal const val GROUP_CAPTION = "Группа"

internal const val TAKE_FROM_ENVELOPE = "Взять из другого конверта"
internal const val MOVE_TO_ENVELOPE = "Перевести в другой конверт"
internal const val RETURN_REST = "Вернуть остаток в Свободные"

internal const val NO_MAIN_CURRENCY_TITLE = "Основная валюта не выбрана"
internal const val CHOOSE_CURRENCY = "Выбрать валюту"
internal const val NOT_STARTED_TITLE = "Бюджет ещё не начат"

internal fun startText(month: YearMonth): String = "Начать с ${RuDates.genitive(month)}"

internal fun coverFromFree(amount: Money): String = "Покрыть из Свободных · ${AllocateEditor.plain(amount)}"

internal fun actionText(action: DetailAction): String = when (action.kind) {
    DetailActionKind.CoverFromFree -> coverFromFree(requireNotNull(action.amount))
    DetailActionKind.Take -> TAKE_FROM_ENVELOPE
    DetailActionKind.Edit -> "Изменить сумму"
    DetailActionKind.Give -> MOVE_TO_ENVELOPE
    DetailActionKind.ReturnRest -> RETURN_REST
}

/**
 * What an envelope had and took in the month: «потрачено X из Z», X — spending net of refunds, as in «Темп», Z =
 * carryover + allocated + coverage = available + X, so Z − X is the amount on the right. Without net spending — where
 * the money came from: «осталось с ноября 8 000 · распределено 8 000», zeros left out. Before the budget start there is
 * no carryover: Z is the allocated amount. An archived envelope with money is marked «в архиве · ». No minor units and no
 * currency sign: it stands at the amount of the row.
 */
internal fun envelopeCaption(envelope: EnvelopeUi, month: YearMonth): String {
    val spent = -envelope.activity.total
    val caption = if (spent.amountMinor <= 0) {
        sourcesCaption(envelope.carryover?.total, envelope.allocated.total, month)
    } else {
        spentCaption(spent, envelope.available?.total?.let { it + spent } ?: envelope.allocated.total)
    }
    return (if (envelope.archived) "в архиве · " else "") + caption
}

/** Caption of a group row, by the same rule over the whole group. */
internal fun groupCaption(group: EnvelopeGroupUi, month: YearMonth): String {
    val members = listOfNotNull(group.own) + group.envelopes
    val currency = group.allocated.currency
    val spent = monthSpent(members, currency)
    return if (spent.amountMinor <= 0) {
        val carry = members.mapNotNull { it.carryover?.total }.takeIf { it.isNotEmpty() }?.sum(currency)
        sourcesCaption(carry, group.allocated, month)
    } else {
        spentCaption(spent, group.available?.let { it + spent } ?: group.allocated)
    }
}

private fun spentCaption(spent: Money, had: Money): String {
    val head = "потрачено ${whole(spent)}"
    return if (had.amountMinor > 0) "$head из ${whole(had)}" else head
}

private fun sourcesCaption(carry: Money?, allocated: Money, month: YearMonth): String = listOfNotNull(
    carry?.takeIf { it.amountMinor > 0 }?.let { "осталось с ${RuDates.genitive(month.minusMonth())} ${whole(it)}" },
    allocated.takeIf { !it.isZero }?.let { "распределено ${whole(it)}" },
).joinToString(" · ")

private fun whole(amount: Money): String =
    AllocateEditor.plain(amount.copy(amountMinor = roundToWholeUnits(amount.amountMinor, amount.currency)))

private fun plain(amount: Money): String = formatAmount(amount, AmountSign.None)

/** What is left; before the budget start there is only the plan and the spending. */
internal fun leftOf(envelope: EnvelopeUi): Money = envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total)

internal fun envelopeData(envelope: EnvelopeUi, caption: String) = EnvelopeRowUi(
    envelope.name, caption, envelopeNote(envelope), leftOf(envelope), envelope.visual.icon, envelope.visual.color,
)

internal fun groupData(group: EnvelopeGroupUi, caption: String, collapsed: Boolean) = EnvelopeRowUi(
    group.name, caption, groupNote(group, collapsed), group.available ?: (group.allocated - group.spent), group.visual.icon,
    group.visual.color,
)

internal fun envelopeNote(envelope: EnvelopeUi): EnvelopeNote? {
    val available = envelope.available?.total ?: return null
    val expected = envelope.expected?.total
    val covered = envelope.covered?.total?.takeIf { envelope.role == EnvelopeRole.Child && it.amountMinor > 0 }
    return when {
        available.amountMinor < 0 && covered != null -> EnvelopeNote(
            EnvelopeNoteKind.Overspent,
            "перерасход · покрыто родителем ${plain(covered)} из ${plain(covered - available)}",
        )
        available.amountMinor < 0 -> EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход")
        expected != null && envelope.expectedExceedsAvailable -> EnvelopeNote(
            EnvelopeNoteKind.Warning,
            "не хватит ${plain(expected - available - (envelope.groupReserve ?: Money.zero(available.currency)))} на регулярные",
        )
        expected != null && envelope.expectedNeedsGroup ->
            EnvelopeNote(EnvelopeNoteKind.Planned, "ожидается ${plain(expected)} — докроет родитель")
        covered != null -> EnvelopeNote(EnvelopeNoteKind.Covered, "перерасход ${plain(covered)} покрыт родителем")
        expected != null && expected.amountMinor > 0 -> EnvelopeNote(EnvelopeNoteKind.Planned, "ожидается ${plain(expected)}")
        else -> null
    }
}

/**
 * Note under the parent's row. Expanded: only the parent's own minus («перерасход напрямую»), the subcategories' minuses
 * show under their own rows. Collapsed: also the uncovered overspending of subcategories, or what the parent covered.
 */
internal fun groupNote(group: EnvelopeGroupUi, collapsed: Boolean): EnvelopeNote? {
    val ownMinus = Money(maxOf(0L, -(group.own?.available?.total?.amountMinor ?: 0L)), group.allocated.currency)
    val missing = group.uncoveredTotal + ownMinus
    val direct = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход напрямую · ${plain(ownMinus)}")
    if (!collapsed) return direct.takeIf { ownMinus.amountMinor > 0 }
    return when {
        ownMinus.amountMinor > 0 && group.uncovered.isEmpty() -> direct
        ownMinus.amountMinor == 0L && group.uncovered.size == 1 -> EnvelopeNote(
            EnvelopeNoteKind.Overspent,
            "${group.uncovered.single().name} в минусе на ${plain(missing)}, родителю нечем покрыть",
        )
        ownMinus.amountMinor == 0L && missing.amountMinor > 0 ->
            EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход подкатегорий · ${plain(missing)}")
        missing.amountMinor > 0 -> EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход группы · ${plain(missing)}")
        group.coveredTotal.amountMinor > 0 ->
            EnvelopeNote(EnvelopeNoteKind.Covered, "покрыл перерасход · ${plain(group.coveredTotal)}")
        else -> null
    }
}

internal fun beforeStartText(start: YearMonth): String = "Бюджет ведётся с ${RuDates.genitive(start)} ${start.year}"

internal fun noRateTitle(warnings: List<BudgetWarning>): String =
    "Нет курса ${warnings.map { it.currency.value }.distinct().joinToString(", ")}"

internal fun noRateNote(warnings: List<BudgetWarning>): String = "не учтено сумм: ${warnings.size}"

/** «Осталось с ноября», of what [month] got from the one before it. */
internal fun carryTitle(month: YearMonth): String = "Осталось с ${RuDates.genitive(month.minusMonth())}"

/** «перерасход ноября (300) списан из Свободных декабря»: why [month] carried less than it could. */
internal fun writtenOffNote(amount: String, month: YearMonth): String =
    "перерасход ${RuDates.genitive(month.minusMonth())} ($amount) списан из Свободных ${RuDates.genitive(month)}"

/** Label of a line of what an envelope is made of in [month]. */
internal fun partTitle(part: CardPart, month: YearMonth): String = when (part.kind) {
    PartKind.Carry -> carryTitle(month)
    PartKind.Allocated -> "Распределено"
    PartKind.Spent -> Words.SPENT
    PartKind.Refunds -> "Возвраты"
    PartKind.Covered -> if (part.amount.amountMinor > 0) "Покрыто родителем" else "Покрыл перерасход"
}

/** What happens to a minus of [amount] (positive) left in [month]. */
internal fun uncoveredWarning(amount: Money, month: YearMonth): String =
    "Если не покрыть до конца ${RuDates.genitive(month)}, ${plain(amount)} спишутся из Свободных " +
        "${RuDates.genitive(month.plusMonth())}."

/** The minus of [envelope], positive. */
internal fun minusOf(envelope: EnvelopeUi, currency: CurrencyCode): Money =
    Money(maxOf(0L, -(envelope.available?.total?.amountMinor ?: 0L)), currency)

/** «Перерасход · 3 120 ֏». */
internal fun overspentTitle(total: Money): String = "${Words.OVERSPENT} · ${plain(total)}"

/** «2 конверта». */
internal fun overspentSubtitle(count: Int): String = ruCount(count, "конверт", "конверта", "конвертов")

internal fun uncategorizedTitle(uncategorized: UncategorizedUi): String =
    uncategorizedTitle(uncategorized.count, uncategorized.total)

internal const val EXPECTED_TITLE = "Ожидается до конца месяца"

/** «зарплата 30 ноя» and, for several incomes, «зарплата 30 ноя и ещё 1». */
internal fun expectedLead(rows: List<ExpectedRowUi>): String {
    val first = rows.first()
    val title = if (first.titleIsPhrase) first.title.replaceFirstChar { it.lowercase() } else first.title
    val lead = title + " " + RuDates.dayMonthShort(first.date)
    return if (rows.size > 1) "$lead и ещё ${rows.size - 1}" else lead
}

/** Second line of the row under «Свободные»: what and when, never whether it covers anything (8.6). */
internal fun expectedSubline(expected: ExpectedIncomeUi): String = expectedLead(expected.rows)

internal fun expectedSheetTitle(month: YearMonth): String = "Ожидается до конца ${RuDates.genitive(month)}"

/** «30 ноя», and for an occurrence that is due and not posted «ждёт с 28 ноя». */
internal fun dueBadge(date: LocalDate, late: Boolean): String = (if (late) "ждёт с " else "") + RuDates.dayMonthShort(date)

/** «3 операции в декабре». */
internal fun operationsTitle(count: Int, month: YearMonth): String =
    "${ruCount(count, "операция", "операции", "операций")} в ${RuDates.prepositional(month)}"

internal const val SUBCATEGORIES = "Подкатегории"

internal const val FROM_SAVINGS_TITLE = "Переводы из накоплений"

internal const val FREE_TITLE = "Свободно для распределения"

/** Under «Перерасход»: what happens to the minuses of [month]. */
internal fun overspentHint(month: YearMonth): String =
    "Не покроете до конца ${RuDates.genitive(month)} — минус спишется из Свободных ${RuDates.genitive(month.plusMonth())}."

internal fun coverAllText(amount: Money): String = "Покрыть все · ${AllocateEditor.plain(amount)}"

/** An envelope of the list «Перерасход»: under its name, the group it is of. */
internal fun overspentData(envelope: EnvelopeUi, month: YearMonth) = EnvelopeRowUi(
    envelope.name,
    when (envelope.role) {
        EnvelopeRole.Pool -> GROUP_CAPTION
        EnvelopeRole.Child -> envelope.groupName.orEmpty()
        EnvelopeRole.Plain -> envelopeCaption(envelope, month)
    },
    null, leftOf(envelope), envelope.visual.icon, envelope.visual.color,
)

/** The months of [range] and the [selected] one beside it, the latest first. */
internal fun monthChoices(range: ClosedRange<YearMonth>?, selected: YearMonth): List<YearMonth> {
    val first = minOf(range?.start ?: selected, selected)
    val last = maxOf(range?.endInclusive ?: selected, selected)
    return generateSequence(last) { it.minusMonth() }.takeWhile { it >= first }.toList()
}

/** What the typed amount does to the free money: the plate under the amount of an envelope. */
internal data class FreePlateUi(val title: String, val detail: String, val icon: String, val short: Boolean = false)

internal fun freePlate(effect: FreeEffect): FreePlateUi {
    val before = formatAmount(effect.before, AmountSign.Auto)
    val change = "$before \u2192 ${formatAmount(effect.after, AmountSign.Auto)}"
    return when (effect) {
        is FreeEffect.Unchanged -> FreePlateUi("Сумма не менялась", before, "account_balance_wallet")
        is FreeEffect.Take -> FreePlateUi("Из Свободных уйдёт ${plain(effect.amount)}", change, "input")
        is FreeEffect.Return -> FreePlateUi("В Свободные вернётся ${plain(effect.amount)}", change, "output")
        is FreeEffect.Short -> FreePlateUi("Свободных не хватает ${plain(effect.missing)}", change, MtIcons.ERROR, short = true)
    }
}

internal const val AFTER_EDIT_TITLE = "Доступно после правки"

internal fun amountTitle(name: String, month: YearMonth): String = "$name \u00B7 ${RuDates.nominative(month)}"

/** Of a category with subcategories — only its own money, by the words of its card. */
internal fun allocatedLabel(state: BudgetUiState.Ready, categoryId: CategoryId): String =
    if (state.groups.any { it.categoryId == categoryId && it.hasSubcategories }) ALLOCATED_TO_GROUP
    else "Распределено в ${RuDates.prepositional(state.month)}"

internal const val ALLOCATED_TO_GROUP = "Распределено на группу"

internal fun wasText(was: Money): String = "было ${formatAmount(was, AmountSign.Auto)}"

internal const val MOVE_AMOUNT_LABEL = "Сумма перевода"

internal fun moveTitle(month: YearMonth): String = "Перевод \u00B7 ${RuDates.nominative(month)}"

internal fun moveWarningText(warning: MoveWarning, month: YearMonth): String = when (warning) {
    is MoveWarning.EnvelopeMinus -> "В «${warning.name}» станет ${formatAmount(warning.after, AmountSign.Auto)}. Если не покрыть до конца " +
        "${RuDates.genitive(month)}, минус спишется из Свободных ${RuDates.genitive(month.plusMonth())}."
    is MoveWarning.FreeMinus -> "Свободно станет ${formatAmount(warning.after, AmountSign.Auto)}."
}

/** What an operation or a recurring rule is called by its [kind], category and [note]: payee, comment, counterpart — the first known. */
internal fun titleOf(
    kind: OperationKind,
    categoryId: CategoryId?,
    note: OperationNote?,
    names: BudgetNames,
    incoming: Boolean,
    refund: Boolean = false,
): String {
    val category = categoryId?.let(names.categories::get)
    return when (kind) {
        OperationKind.TRANSFER -> {
            val other = if (incoming) note?.transferFrom else note?.transferTo
            val otherName = other?.let(names.accounts::get)
            when {
                otherName != null && incoming -> "Перевод с «$otherName»"
                otherName != null -> "Перевод на «$otherName»"
                else -> "Перевод"
            }
        }
        OperationKind.DEBT -> {
            val who = note?.payee
            when {
                who != null && incoming -> "Вернул долг: $who"
                who != null -> "Дал в долг: $who"
                incoming -> "Долг вернули"
                else -> "Дал в долг"
            }
        }
        OperationKind.INCOME -> if (refund) {
            note?.payee ?: note?.comment ?: category ?: "Возврат"
        } else {
            category ?: note?.payee ?: note?.comment ?: "Доход"
        }
        OperationKind.EXPENSE -> note?.payee ?: note?.comment ?: category ?: "Расход"
    }
}
