package app.moneta.core.analytics.internal

import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsInput
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.report.PriceChange
import app.moneta.core.analytics.report.RecurrencePeriod
import app.moneta.core.analytics.report.RecurringOccurrence
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.recurring.lastDate
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/**
 * Finds subscriptions: expenses of one category, comment, currency and payee whose neighbours are a week (7 +- 3 days),
 * a month (28-34 days) or a year (365 +- 3 days) apart with amounts within 15 %. A pattern is at least three payments
 * of one period and is active when the last payment is not older than two periods.
 *
 * A group is split by payee only when at least two named payees have three payments each; payments without a payee
 * are then a payee of their own. Payments of other payees still count as the surroundings of a chain (a similar
 * payment between two links, a weekly chain buried in frequent purchases). A steady-priced chain does not see the
 * payments that form steady-priced chains of other payees (of any period): two subscriptions of one category do not
 * hide each other. A chain with a floating price sees everything, as before: groceries stay groceries.
 */
internal object RecurringDetector {
    private const val SIMILARITY_PERCENT = 15L
    private const val MIN_PAYMENTS = 3
    private const val PRICE_STEP_PERCENT = 1L
    /** A price rise stays visible for a year after the first payment at the new price (two years for a yearly one). */
    private const val PRICE_CHANGE_DAYS = 365L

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
            val withoutComment = groupKey.second == null
            val namedPayees = items.indices.filter { items[it].payeeId != null }.groupBy { items[it].payeeId }
            val split = namedPayees.values.count { it.size >= MIN_PAYMENTS } >= 2
            val byPayee = if (split) {
                items.indices.groupBy { items[it].payeeId }.values.filter { it.size >= MIN_PAYMENTS }
            } else {
                listOf(items.indices.toList())
            }
            val inSteadyChain = BooleanArray(items.size)
            if (split) {
                for (spec in specs) {
                    for (own in byPayee) {
                        chainsOf(days, amounts, own, own.size, spec, withoutComment)
                            .filter { hasSteadyPrice(amounts, it) }
                            .forEach { chain -> chain.forEach { inSteadyChain[it] = true } }
                    }
                }
            }
            for (spec in specs) {
                val chains = if (!split) {
                    chainsOf(days, amounts, byPayee.single(), byPayee.single().size, spec, withoutComment)
                } else {
                    byPayee.flatMap { own ->
                        val payee = items[own.first()].payeeId
                        val others = items.indices.filter { items[it].payeeId != payee }
                        val steady = chainsOf(days, amounts, own + others.filter { !inSteadyChain[it] }, own.size, spec, withoutComment)
                            .filter { hasSteadyPrice(amounts, it) }
                        val taken = steady.flatten().toHashSet()
                        val floating = chainsOf(days, amounts, own + others, own.size, spec, withoutComment)
                            .filter { chain -> !hasSteadyPrice(amounts, chain) && chain.none { it in taken } }
                        steady + floating
                    }
                }
                for (chain in chains) {
                    val isActive = today - days[chain.last()] <= spec.activeDays
                    val keyPayee = if (split) items[chain.first()].payeeId else null
                    result += buildPattern(
                        input, groupKey.second, split, keyPayee, chain.map { items[it] }, spec, isActive, converter, accountAmounts,
                        currencyOfAccount,
                    )
                }
            }
        }
        return result
    }

    /**
     * Chains of one [spec] among [members], indices into the group (it is sorted by date, so are sorted indices): the
     * first [ownCount] are the payments of one payee and form the chains, the rest are only their surroundings.
     */
    private fun chainsOf(
        groupDays: LongArray,
        groupAmounts: LongArray,
        members: List<Int>,
        ownCount: Int,
        spec: Spec,
        withoutComment: Boolean,
    ): List<List<Int>> {
        val isOwn = HashSet(members.subList(0, ownCount))
        val sorted = members.sorted()
        val days = LongArray(sorted.size) { groupDays[sorted[it]] }
        val amounts = LongArray(sorted.size) { groupAmounts[sorted[it]] }
        val previous = IntArray(sorted.size) { -1 }
        val length = IntArray(sorted.size)
        val tails = ArrayList<Int>()
        for (j in sorted.indices) {
            if (sorted[j] !in isOwn) continue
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
        val result = ArrayList<List<Int>>()
        for (tail in tails) {
            if (length[tail] < MIN_PAYMENTS) continue
            val chain = ArrayList<Int>()
            var cursor = tail
            while (cursor >= 0) {
                chain += cursor
                cursor = previous[cursor]
            }
            chain.reverse()
            if (spec.period == RecurrencePeriod.WEEK && withoutComment && isBuriedInGroup(days, chain)) continue
            result += chain.map { sorted[it] }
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

    /**
     * Frequent purchases of one category without a comment (groceries, coffee) contain chains of similar amounts every
     * 4-10 days; a weekly payment without a comment counts only when the group has fewer other payments in its span.
     */
    private fun isBuriedInGroup(days: LongArray, chain: List<Int>): Boolean {
        val from = days[chain.first()]
        val to = days[chain.last()]
        val inSpan = days.count { it in from..to }
        return inSpan - chain.size >= chain.size
    }

    /** A price that changed at most once along the chain: a subscription (maybe after a rise), not purchases. */
    private fun hasSteadyPrice(amounts: LongArray, chain: List<Int>): Boolean =
        chain.zipWithNext().count { (a, b) -> amounts[a] != amounts[b] } <= 1

    private fun isSimilar(previous: Long, next: Long): Boolean =
        previous > 0 && kotlin.math.abs(next - previous) * 100 <= SIMILARITY_PERCENT * previous

    private fun normalized(comment: String?): String? = comment?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun buildPattern(
        input: AnalyticsInput,
        comment: String?,
        split: Boolean,
        keyPayee: PayeeId?,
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
        val payee = keyPayee?.let { "|${it.value}" }.orEmpty()
        val key = RecurringPatternKey("${categoryId?.value ?: "-"}|${comment ?: "-"}|${currency.value}|${spec.period.name}$payee")
        val unit = when (spec.period) {
            RecurrencePeriod.WEEK -> PeriodUnit.WEEK
            RecurrencePeriod.MONTH -> PeriodUnit.MONTH
            RecurrencePeriod.YEAR -> PeriodUnit.YEAR
        }

        var priceChange: PriceChange? = null
        val n = amounts.size
        val current = amounts[n - 1]
        var stepAt = n - 1
        while (stepAt > 0 && amounts[stepAt - 1] == current) stepAt--
        if (stepAt >= 2 && amounts[stepAt - 2] == amounts[stepAt - 1]) {
            val before = amounts[stepAt - 1]
            val since = payments[stepAt].date
            val recent = input.today.toEpochDays() - since.toEpochDays() <= maxOf(PRICE_CHANGE_DAYS, spec.activeDays)
            if (current > before && (current - before) * 100 >= PRICE_STEP_PERCENT * before && recent) {
                priceChange = PriceChange(Money(before, currency), Money(current, currency), (current - before).toDouble() / before, since)
            }
        }

        val accountAmount = accountAmounts[last.operationId]?.amountMinor ?: last.original.amountMinor
        // A one-time rule (a future operation of 7.6) says nothing about repeating.
        val oneTime = input.recurringOperations.filter { it.isOneTime }.mapTo(mutableSetOf()) { it.id }
        // A finished one tells nothing about the payments to come.
        val finished = input.recurringOperations.filter { rule -> rule.rule.lastDate()?.let { it < input.today } == true }.mapTo(mutableSetOf()) { it.id }
        val ruleFromOperations = payments.mapNotNull { it.recurringOperationId }.lastOrNull { it !in oneTime && it !in finished }
        val ruleId: RecurringOperationId? = ruleFromOperations ?: input.recurringOperations.firstOrNull { rule ->
            if (rule.isOneTime || rule.id in finished) return@firstOrNull false
            val details = rule.details as? OperationDetails.Expense ?: return@firstOrNull false
            val ruleAmount = details.original ?: currencyOfAccount[details.accountId]?.let { Money(details.amountMinor, it) }
            val sameAmount = ruleAmount != null && ruleAmount.currency == currency && isSimilar(typical.amountMinor, ruleAmount.amountMinor)
            // A rule made from the form keeps only the amount of the account: a dollar payment from a dram card.
            val sameAccountAmount = details.original == null && details.accountId == last.accountId &&
                isSimilar(accountAmount, details.amountMinor)
            val samePayee = details.payeeId == null || last.payeeId == null || details.payeeId == last.payeeId
            (details.categoryId ?: CategoryId.UNCATEGORIZED) == last.categoryId && samePayee &&
                rule.rule.unit == unit && rule.rule.step == 1 && (sameAmount || sameAccountAmount)
        }?.id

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
            // The last payment was the last of its rule: it is over, not to be offered as a new one.
            isActive = isActive && last.recurringOperationId !in finished,
            byPayee = split,
        )
    }
}
