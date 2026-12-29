package app.moneta.feature.operations.recurring.logic

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.firstDates
import app.moneta.feature.operations.entry.logic.AmountCaret
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.positionIn
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.entry.logic.EntryError
import app.moneta.feature.operations.entry.logic.MoneyCarry
import app.moneta.feature.operations.entry.logic.noAccount
import app.moneta.feature.operations.entry.logic.EntryKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** A debt rule has no kind to switch: only its amount and schedule change. */
internal enum class RuleKind { Expense, Income, Transfer, Debt }

internal enum class RuleEnding { Never, Date, Count }

internal sealed interface RuleResult {
    data class Valid(val input: RecurringOperationInput) : RuleResult
    data class Invalid(val error: EntryError) : RuleResult
}

/**
 * Everything the user has typed or chosen in the form of a rule. «Every N days instead of a calendar month» is
 * [interval] `MONTH` with [calendarMonth] off: it is stored as a `DAY` rule, so the form opens such a rule as
 * `DAY` with a step.
 */
internal data class RecurringFormState(
    val kind: RuleKind,
    val amount: AmountExpression,
    /** The credited amount of a transfer between currencies. */
    val toAmount: AmountExpression,
    val focused: AmountSlot,
    val accountId: AccountId?,
    val toAccountId: AccountId?,
    val categoryId: CategoryId?,
    val payeeId: PayeeId?,
    val comment: String,
    /** The debt the rule was opened with: it keeps the direction and the counterparty. */
    val debt: OperationDetails.Debt?,
    val interval: PeriodUnit,
    /** The step of `DAY`, `WEEK`, calendar `MONTH` and `YEAR`. */
    val step: Int,
    val calendarMonth: Boolean,
    /** The step of «every N days» of a month without the calendar. */
    val dayStep: Int,
    val weekdays: Set<DayOfWeek>,
    val monthDay: Int,
    val startDate: LocalDate,
    val ending: RuleEnding,
    val endDate: LocalDate,
    val count: Int,
    /** `null` — the keypad types at the end of the amount. */
    val caret: AmountCaret? = null,
    /** Of a rule whose account changed for one in another currency. */
    val carry: MoneyCarry = MoneyCarry(),
) {
    fun amountOf(slot: AmountSlot): AmountExpression = if (slot == AmountSlot.From) amount else toAmount

    /** Position of the caret in the shown amount of [slot]; `null` — at its end. */
    fun caretIn(slot: AmountSlot): Int? = amountOf(slot).let { it.fieldPosition(it.display, caret.positionIn(slot, it)) }

    val byDays: Boolean get() = interval == PeriodUnit.MONTH && !calendarMonth

    val shownStep: Int get() = if (byDays) dayStep else step

    val entryKind: EntryKind
        get() = when (kind) {
            RuleKind.Expense, RuleKind.Debt -> EntryKind.Expense
            RuleKind.Income -> EntryKind.Income
            RuleKind.Transfer -> EntryKind.Transfer
        }

    fun categoryMode(accounts: List<Account>): CategoryMode {
        if (kind == RuleKind.Debt) return CategoryMode.None
        return CategoryRule.modeFor(entryKind, accounts.firstOrNull { it.id == accountId }, accounts.firstOrNull { it.id == toAccountId })
    }

    fun withKind(newKind: RuleKind, accounts: List<Account>): RecurringFormState {
        if (kind == RuleKind.Debt || newKind == RuleKind.Debt || newKind == kind) return this
        var next = copy(kind = newKind, focused = AmountSlot.From)
        if (newKind == RuleKind.Income || kind == RuleKind.Income) next = next.copy(payeeId = null)
        if (newKind == RuleKind.Transfer) {
            val from = accounts.firstOrNull { it.id == accountId }
            if (from != null && (toAccountId == null || toAccountId == from.id)) {
                next = next.copy(toAccountId = EntryDefaults.defaultTransferTarget(from, accounts, emptyList())?.id)
            }
        }
        return next.withReconciledCategory(this, accounts)
    }

    fun withAccount(id: AccountId, accounts: List<Account>): RecurringFormState {
        if (accountId == id) return this
        var next = copy(accountId = id)
        val from = accounts.firstOrNull { it.id == id }
        if (kind == RuleKind.Transfer && from != null && toAccountId == id) {
            next = next.copy(toAccountId = EntryDefaults.defaultTransferTarget(from, accounts, emptyList())?.id)
        }
        return next.withReconciledCategory(this, accounts)
    }

    fun withToAccount(id: AccountId, accounts: List<Account>): RecurringFormState =
        if (toAccountId == id || accountId == id) this else copy(toAccountId = id).withReconciledCategory(this, accounts)

    /** The category is dropped once the accounts or the kind change what a category may be here. */
    private fun withReconciledCategory(old: RecurringFormState, accounts: List<Account>): RecurringFormState =
        if (old.categoryMode(accounts) == categoryMode(accounts)) this else copy(categoryId = null)

    fun withInterval(unit: PeriodUnit): RecurringFormState = copy(interval = unit)

    /** [delta] of the stepper «Раз в N»; the step stays in 1..[MAX_STEP]. */
    fun withStepChange(delta: Int): RecurringFormState =
        if (byDays) copy(dayStep = (dayStep + delta).coerceIn(1, MAX_STEP)) else copy(step = (step + delta).coerceIn(1, MAX_STEP))

    fun withCalendarMonth(on: Boolean): RecurringFormState = copy(calendarMonth = on)

    /** A day of the week is switched; the last chosen day cannot be switched off. */
    fun withWeekdayToggled(day: DayOfWeek): RecurringFormState = when {
        day !in weekdays -> copy(weekdays = weekdays + day)
        weekdays.size == 1 -> this
        else -> copy(weekdays = weekdays - day)
    }

    /** 31 is «the last day of the month». */
    fun withMonthDay(day: Int): RecurringFormState = copy(monthDay = day.coerceIn(1, LAST_DAY))

    /** The start moves; the day of the month and the day of the week that followed the old start follow the new one. */
    fun withStartDate(date: LocalDate): RecurringFormState = copy(
        startDate = date,
        monthDay = if (monthDay == startDate.day) date.day else monthDay,
        weekdays = if (weekdays == setOf(startDate.dayOfWeek)) setOf(date.dayOfWeek) else weekdays,
        endDate = maxOf(endDate, date),
    )

    fun withEnding(value: RuleEnding): RecurringFormState = copy(ending = value)

    fun withEndDate(date: LocalDate): RecurringFormState = copy(endDate = maxOf(date, startDate))

    fun withCountChange(delta: Int): RecurringFormState = copy(count = (count + delta).coerceIn(MIN_COUNT, MAX_COUNT))

    fun withComment(text: String): RecurringFormState = copy(comment = text)

    /** The schedule as the form sets it; `null` while it is invalid. */
    fun rule(): RecurrenceRule? {
        val end = endDate.takeIf { ending == RuleEnding.Date }
        val times = count.takeIf { ending == RuleEnding.Count }
        return try {
            when {
                byDays -> RecurrenceRule(startDate, end, PeriodUnit.DAY, dayStep, count = times)
                interval == PeriodUnit.WEEK -> RecurrenceRule(startDate, end, interval, step, weekdays = weekdays, count = times)
                interval == PeriodUnit.MONTH -> RecurrenceRule(startDate, end, interval, step, monthDay = monthDay, count = times)
                else -> RecurrenceRule(startDate, end, interval, step, count = times)
            }
        } catch (_: DomainException.InvalidInput) {
            null
        }
    }

    /** The «Ближайшие» line: the next dates from [today] (or from the start, when it is later). */
    fun nextDates(today: LocalDate, count: Int = if (interval == PeriodUnit.YEAR) YEAR_PREVIEW else PREVIEW): String {
        val rule = rule() ?: return NO_DATES
        val dates = rule.firstDates(maxOf(startDate, today), count)
        if (dates.isEmpty()) return NO_DATES
        return dates.joinToString(" · ") { date ->
            when {
                interval == PeriodUnit.WEEK -> "${RuDates.weekdayShort(date.dayOfWeek)} ${RuDates.dayMonthShort(date)}"
                interval == PeriodUnit.YEAR -> "${RuDates.dayMonthShort(date)} ${date.year}"
                else -> RuDates.dayMonthShort(date)
            }
        }
    }

    /**
     * [original] is the rule being edited; [hasHandled] — it already has posted or skipped occurrences. A changed
     * schedule of such a rule (or of one that already tracks from a date, e.g. an imported one) counts only from
     * tomorrow, or from its later `trackFrom`: the occurrences handled before keep their meaning.
     */
    fun toInput(
        accounts: List<Account>,
        original: RecurringOperation?,
        hasHandled: Boolean,
        today: LocalDate,
    ): RuleResult {
        val from = accounts.firstOrNull { it.id == accountId } ?: return RuleResult.Invalid(noAccount(accountId))
        val fromMinor = when (val result = amount.evaluate(CurrencyMinorUnits.of(from.currency))) {
            AmountResult.Empty -> return RuleResult.Invalid(EntryError.NoAmount)
            AmountResult.NotPositive -> return RuleResult.Invalid(EntryError.NotPositive)
            AmountResult.TooLarge -> return RuleResult.Invalid(EntryError.TooLarge)
            is AmountResult.Value -> result.minor
        }
        val details: OperationDetails = when (kind) {
            RuleKind.Expense -> OperationDetails.Expense(from.id, fromMinor, categoryId, payeeId)
            RuleKind.Income -> OperationDetails.Income(from.id, fromMinor, categoryId, payeeId)
            RuleKind.Debt -> requireNotNull(debt).copy(amountMinor = fromMinor)
            RuleKind.Transfer -> {
                val to = accounts.firstOrNull { it.id == toAccountId } ?: return RuleResult.Invalid(noAccount(toAccountId))
                if (to.id == from.id) return RuleResult.Invalid(EntryError.SameAccount)
                val toMinor = if (to.currency == from.currency) {
                    fromMinor
                } else {
                    when (val result = toAmount.evaluate(CurrencyMinorUnits.of(to.currency))) {
                        AmountResult.Empty -> return RuleResult.Invalid(EntryError.NoToAmount)
                        AmountResult.NotPositive -> return RuleResult.Invalid(EntryError.NotPositive)
                        AmountResult.TooLarge -> return RuleResult.Invalid(EntryError.TooLarge)
                        is AmountResult.Value -> result.minor
                    }
                }
                val category = categoryId.takeIf { categoryMode(accounts) == CategoryMode.TransferOptional }
                OperationDetails.Transfer(from.id, fromMinor, to.id, toMinor, category)
            }
        }
        val schedule = rule() ?: return RuleResult.Invalid(EntryError.NotPositive)
        val trackFrom = when {
            original == null -> null
            (hasHandled || original.trackFrom != null) && scheduleChanged(original.rule, schedule) ->
                maxOf(original.trackFrom ?: today.plus(1, DateTimeUnit.DAY), today.plus(1, DateTimeUnit.DAY))
            else -> original.trackFrom
        }
        return RuleResult.Valid(RecurringOperationInput(details, comment.trim().ifEmpty { null }, schedule, trackFrom))
    }

    companion object {
        const val MAX_STEP = 999
        const val MAX_COUNT = 999

        /** One occurrence is a one-time rule (7.6), which waits in the feed and is not listed among the repeating ones. */
        const val MIN_COUNT = 2
        const val LAST_DAY = 31
        const val DEFAULT_DAY_STEP = 30
        private const val DEFAULT_COUNT = 12
        private const val DEFAULT_END_MONTHS = 6
        private const val PREVIEW = 3
        private const val YEAR_PREVIEW = 2
        private const val NO_DATES = "—"

        /** The form of a new rule: a monthly expense that starts [today]. */
        fun new(today: LocalDate, accountId: AccountId?): RecurringFormState = base(
            kind = RuleKind.Expense,
            accountId = accountId,
            startDate = today,
            interval = PeriodUnit.MONTH,
        )

        /** The form of an existing rule; a `DAY` rule is opened as «День, раз в N». */
        fun fromRule(rule: RecurringOperation, accounts: List<Account>): RecurringFormState {
            val schedule = rule.rule
            fun digits(id: AccountId) = accounts.firstOrNull { it.id == id }?.let { CurrencyMinorUnits.of(it.currency) } ?: DEFAULT_DIGITS
            val state = base(
                kind = RuleKind.Expense,
                accountId = null,
                startDate = schedule.startDate,
                interval = schedule.unit,
            ).copy(
                comment = rule.comment.orEmpty(),
                step = schedule.step,
                weekdays = schedule.effectiveWeekdays,
                monthDay = schedule.effectiveMonthDay,
                ending = when {
                    schedule.endDate != null -> RuleEnding.Date
                    schedule.count != null -> RuleEnding.Count
                    else -> RuleEnding.Never
                },
                endDate = schedule.endDate ?: defaultEndDate(schedule.startDate),
                count = schedule.count ?: DEFAULT_COUNT,
            )
            return when (val details = rule.details) {
                is OperationDetails.Expense -> state.copy(
                    kind = RuleKind.Expense,
                    accountId = details.accountId,
                    amount = AmountExpression.ofMinor(details.amountMinor, digits(details.accountId)),
                    categoryId = details.categoryId,
                    payeeId = details.payeeId,
                )
                is OperationDetails.Income -> state.copy(
                    kind = RuleKind.Income,
                    accountId = details.accountId,
                    amount = AmountExpression.ofMinor(details.amountMinor, digits(details.accountId)),
                    categoryId = details.categoryId,
                    payeeId = details.payeeId,
                )
                is OperationDetails.Transfer -> state.copy(
                    kind = RuleKind.Transfer,
                    accountId = details.fromAccountId,
                    toAccountId = details.toAccountId,
                    amount = AmountExpression.ofMinor(details.fromAmountMinor, digits(details.fromAccountId)),
                    toAmount = AmountExpression.ofMinor(details.toAmountMinor, digits(details.toAccountId)),
                    categoryId = details.categoryId,
                )
                is OperationDetails.Debt -> state.copy(
                    kind = RuleKind.Debt,
                    accountId = details.accountId,
                    amount = AmountExpression.ofMinor(details.amountMinor, digits(details.accountId)),
                    debt = details,
                )
            }
        }

        /**
         * «Сделать регулярной»: the form filled from [operation] with the period of the detector. The start is the
         * operation date plus one period, and one more while it is before [today]; the week day and the day of the
         * month are those of the operation.
         */
        fun fromOperation(
            operation: Operation,
            unit: PeriodUnit,
            step: Int,
            today: LocalDate,
            accounts: List<Account>,
        ): RecurringFormState {
            fun digits(id: AccountId) = accounts.firstOrNull { it.id == id }?.let { CurrencyMinorUnits.of(it.currency) } ?: DEFAULT_DIGITS
            val period = step.coerceAtLeast(1)
            var start = operation.date.plus(period, dateUnit(unit))
            var shifts = 1
            while (start < today) {
                shifts++
                start = operation.date.plus(period * shifts, dateUnit(unit))
            }
            val state = base(RuleKind.Expense, null, start, unit).copy(
                step = period,
                weekdays = setOf(operation.date.dayOfWeek),
                monthDay = operation.date.day,
                comment = operation.comment.orEmpty(),
            )
            return when (val details = operation.details) {
                is OperationDetails.Expense -> state.copy(
                    accountId = details.accountId,
                    amount = AmountExpression.ofMinor(details.amountMinor, digits(details.accountId)),
                    categoryId = details.categoryId,
                    payeeId = details.payeeId,
                )
                is OperationDetails.Income -> state.copy(
                    kind = RuleKind.Income,
                    accountId = details.accountId,
                    amount = AmountExpression.ofMinor(details.amountMinor, digits(details.accountId)),
                    categoryId = details.categoryId,
                    payeeId = details.payeeId,
                )
                is OperationDetails.Transfer -> state.copy(
                    kind = RuleKind.Transfer,
                    accountId = details.fromAccountId,
                    toAccountId = details.toAccountId,
                    amount = AmountExpression.ofMinor(details.fromAmountMinor, digits(details.fromAccountId)),
                    toAmount = AmountExpression.ofMinor(details.toAmountMinor, digits(details.toAccountId)),
                    categoryId = details.categoryId,
                )
                is OperationDetails.Debt -> state.copy(
                    kind = RuleKind.Debt,
                    accountId = details.accountId,
                    amount = AmountExpression.ofMinor(details.amountMinor, digits(details.accountId)),
                    debt = details,
                )
            }
        }

        /**
         * The form of a transfer to [loan] from [source] that pays the schedule row dated [startDate]: monthly on the
         * payment day of the loan. In another currency than the loan the payment goes to the credited amount only.
         */
        fun forLoan(
            loan: Account,
            source: Account?,
            paymentMinor: Long,
            startDate: LocalDate,
            payDay: Int,
        ): RecurringFormState {
            val sameCurrency = source == null || source.currency == loan.currency
            val digits = CurrencyMinorUnits.of(loan.currency)
            val payment = AmountExpression.ofMinor(paymentMinor, digits)
            return base(RuleKind.Transfer, source?.id, startDate, PeriodUnit.MONTH).copy(
                toAccountId = loan.id,
                amount = if (sameCurrency) payment else AmountExpression(),
                toAmount = payment,
                comment = loan.name,
                monthDay = payDay,
            )
        }

        private const val DEFAULT_DIGITS = 2

        private fun base(kind: RuleKind, accountId: AccountId?, startDate: LocalDate, interval: PeriodUnit) = RecurringFormState(
            kind = kind,
            amount = AmountExpression(),
            toAmount = AmountExpression(),
            focused = AmountSlot.From,
            accountId = accountId,
            toAccountId = null,
            categoryId = null,
            payeeId = null,
            comment = "",
            debt = null,
            interval = interval,
            step = 1,
            calendarMonth = true,
            dayStep = DEFAULT_DAY_STEP,
            weekdays = setOf(startDate.dayOfWeek),
            monthDay = startDate.day,
            startDate = startDate,
            ending = RuleEnding.Never,
            endDate = defaultEndDate(startDate),
            count = DEFAULT_COUNT,
        )

        private fun defaultEndDate(start: LocalDate): LocalDate = start.plus(DEFAULT_END_MONTHS, DateTimeUnit.MONTH)

        private fun dateUnit(unit: PeriodUnit): DateTimeUnit.DateBased = when (unit) {
            PeriodUnit.DAY -> DateTimeUnit.DAY
            PeriodUnit.WEEK -> DateTimeUnit.WEEK
            PeriodUnit.MONTH -> DateTimeUnit.MONTH
            PeriodUnit.YEAR -> DateTimeUnit.YEAR
        }

        private data class ScheduleKey(
            val unit: PeriodUnit,
            val step: Int,
            val weekdays: Set<DayOfWeek>?,
            val monthDay: Int?,
            val startDate: LocalDate,
        )

        private fun key(rule: RecurrenceRule) = ScheduleKey(
            unit = rule.unit,
            step = rule.step,
            weekdays = rule.effectiveWeekdays.takeIf { rule.unit == PeriodUnit.WEEK },
            monthDay = rule.effectiveMonthDay.takeIf { rule.unit == PeriodUnit.MONTH },
            startDate = rule.startDate,
        )

        private fun scheduleChanged(old: RecurrenceRule, new: RecurrenceRule): Boolean = key(old) != key(new)
    }
}
