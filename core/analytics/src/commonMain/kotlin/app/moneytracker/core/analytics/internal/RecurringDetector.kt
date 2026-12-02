package app.moneytracker.core.analytics.internal

import app.moneytracker.core.analytics.AnalyticsFlow
import app.moneytracker.core.analytics.AnalyticsInput
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.report.PriceChange
import app.moneytracker.core.analytics.report.RecurrencePeriod
import app.moneytracker.core.analytics.report.RecurringOccurrence
import app.moneytracker.core.analytics.report.RecurringPattern
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.recurring.RecurringOperationInput
import app.moneytracker.core.model.recurring.RecurringPatternKey
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/**
 * Finds subscriptions: expenses of one category, comment and currency whose neighbours are a week (7 +- 3 days),
 * a month (28-34 days) or a year (365 +- 3 days) apart with amounts within 15 %. A pattern is at least three payments
 * of one period and is active when the last payment is not older than two periods.
 */
internal object RecurringDetector {
    private const val SIMILARITY_PERCENT = 15L
    private const val MIN_PAYMENTS = 3
    private const val PRICE_STEP_PERCENT = 1L

    private class Spec(val period: RecurrencePeriod, val minGap: Long, val maxGap: Long, val activeDays: Long, val perYear: Long)

    private val specs = listOf(
        Spec(RecurrencePeriod.WEEK, 4, 10, 14, 52),
        Spec(RecurrencePeriod.MONTH, 28, 34, 62, 12),
        Spec(RecurrencePeriod.YEAR, 362, 368, 730, 1),
    )

    fun detect(input: AnalyticsInput, flows: List<AnalyticsFlow>, converter: MainConverter): List<RecurringPattern> {
        val groups = flows
            .filter { it.kind == OperationKind.EXPENSE && it.type == FlowType.EXPENSE }
            .groupBy { Triple(it.categoryId, normalized(it.comment), it.original.currency) }
            .filterValues { it.size >= MIN_PAYMENTS }
        if (groups.isEmpty()) return emptyList()
        val accountAmounts by lazy {
            input.operations.mapNotNull { operation ->
                (operation.details as? OperationDetails.Expense)?.let { operation.id to it }
            }.toMap()
        }
        val currencyOfAccount = input.accounts.associate { it.id to it.currency }
        val today = input.today.toEpochDays()
        val result = ArrayList<RecurringPattern>()

        for ((groupKey, items) in groups) {
            val days = LongArray(items.size) { items[it].date.toEpochDays() }
            val amounts = LongArray(items.size) { items[it].original.amountMinor }
            for (spec in specs) {
                val previous = IntArray(items.size) { -1 }
                val length = IntArray(items.size)
                val tails = ArrayList<Int>()
                for (j in items.indices) {
                    var attached = -1
                    var t = tails.size - 1
                    while (t >= 0) {
                        val i = tails[t]
                        val gap = days[j] - days[i]
                        if (gap > spec.maxGap) break
                        if (gap >= spec.minGap && isSimilar(amounts[i], amounts[j]) && nothingSimilarBetween(days, amounts, i, j)) {
                            attached = i
                            tails.removeAt(t)
                            break
                        }
                        t--
                    }
                    previous[j] = attached
                    length[j] = if (attached < 0) 1 else length[attached] + 1
                    tails += j
                }
                for (tail in tails) {
                    if (length[tail] < MIN_PAYMENTS) continue
                    val chain = ArrayList<Int>()
                    var cursor = tail
                    while (cursor >= 0) {
                        chain += cursor
                        cursor = previous[cursor]
                    }
                    chain.reverse()
                    val isActive = today - days[tail] <= spec.activeDays
                    result += buildPattern(
                        input, groupKey.second, chain.map { items[it] }, spec, isActive, converter, accountAmounts, currencyOfAccount,
                    )
                }
            }
        }
        return result
    }

    /**
     * A link between two payments counts only when no other payment of the group between them has a similar amount:
     * otherwise a dense group (groceries) would give "weekly" links and a monthly subscription — yearly ones.
     */
    private fun nothingSimilarBetween(days: LongArray, amounts: LongArray, i: Int, j: Int): Boolean {
        var k = j - 1
        while (k > i && days[k] > days[i]) {
            if (days[k] < days[j] && isSimilar(amounts[i], amounts[k])) return false
            k--
        }
        return true
    }

    private fun isSimilar(previous: Long, next: Long): Boolean =
        previous > 0 && kotlin.math.abs(next - previous) * 100 <= SIMILARITY_PERCENT * previous

    private fun normalized(comment: String?): String? = comment?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun buildPattern(
        input: AnalyticsInput,
        comment: String?,
        payments: List<AnalyticsFlow>,
        spec: Spec,
        isActive: Boolean,
        converter: MainConverter,
        accountAmounts: Map<OperationId, OperationDetails.Expense>,
        currencyOfAccount: Map<AccountId, CurrencyCode>,
    ): RecurringPattern {
        val last = payments.last()
        val currency = last.original.currency
        val amounts = payments.map { it.original.amountMinor }
        val lastThree = amounts.takeLast(MIN_PAYMENTS)
        val typical = Money(lastThree.sorted()[1], currency)
        val categoryId = last.categoryId.takeIf { it != CategoryId.UNCATEGORIZED }
        val key = RecurringPatternKey("${categoryId?.value ?: "-"}|${comment ?: "-"}|${currency.value}|${spec.period.name}")
        val unit = when (spec.period) {
            RecurrencePeriod.WEEK -> PeriodUnit.WEEK
            RecurrencePeriod.MONTH -> PeriodUnit.MONTH
            RecurrencePeriod.YEAR -> PeriodUnit.YEAR
        }

        var priceChange: PriceChange? = null
        val n = amounts.size
        if (n >= MIN_PAYMENTS) {
            val before = amounts[n - 2]
            var run = 1
            while (n - 2 - run >= 0 && amounts[n - 2 - run] == before) run++
            if (amounts[n - 1] > before && run >= 2 && (amounts[n - 1] - before) * 100 >= PRICE_STEP_PERCENT * before) {
                priceChange = PriceChange(
                    Money(before, currency), Money(amounts[n - 1], currency),
                    (amounts[n - 1] - before).toDouble() / before, last.date,
                )
            }
        }

        val ruleFromOperations = payments.mapNotNull { it.recurringOperationId }.lastOrNull()
        val ruleId: RecurringOperationId? = ruleFromOperations ?: input.recurringOperations.firstOrNull { rule ->
            val details = rule.details as? OperationDetails.Expense ?: return@firstOrNull false
            val ruleAmount = details.original ?: currencyOfAccount[details.accountId]?.let { Money(details.amountMinor, it) }
            (details.categoryId ?: CategoryId.UNCATEGORIZED) == last.categoryId &&
                rule.rule.unit == unit && rule.rule.step == 1 &&
                ruleAmount != null && ruleAmount.currency == currency && isSimilar(typical.amountMinor, ruleAmount.amountMinor)
        }?.id

        val accountAmount = accountAmounts[last.operationId]?.amountMinor ?: last.original.amountMinor
        val next = when (spec.period) {
            RecurrencePeriod.WEEK -> last.date.plus(1, DateTimeUnit.WEEK)
            RecurrencePeriod.MONTH -> last.date.plus(1, DateTimeUnit.MONTH)
            RecurrencePeriod.YEAR -> last.date.plus(1, DateTimeUnit.YEAR)
        }
        return RecurringPattern(
            key = key,
            categoryId = categoryId,
            comment = last.comment?.trim()?.takeIf { it.isNotEmpty() },
            accountId = last.accountId,
            payeeId = last.payeeId,
            period = spec.period,
            typicalAmount = typical,
            lastAmount = Money(amounts.last(), currency),
            typicalDay = when (spec.period) {
                RecurrencePeriod.WEEK -> last.date.dayOfWeek.isoDayNumber
                RecurrencePeriod.MONTH -> last.date.day
                RecurrencePeriod.YEAR -> last.date.dayOfYear
            },
            annualCost = converter.convert(typical, input.today)?.let { Money(it.amountMinor * spec.perYear, it.currency) },
            priceChange = priceChange,
            amountVaries = lastThree.toSet().size >= MIN_PAYMENTS,
            firstDate = payments.first().date,
            lastDate = last.date,
            occurrences = payments.map { RecurringOccurrence(it.operationId, it.date, it.original) },
            ruleId = ruleId,
            isRegular = ruleId != null,
            prefill = RecurringOperationInput(
                OperationDetails.Expense(last.accountId, accountAmount, categoryId, last.payeeId),
                last.comment,
                RecurrenceRule(next, null, unit, 1),
            ),
            isActive = isActive,
        )
    }
}
