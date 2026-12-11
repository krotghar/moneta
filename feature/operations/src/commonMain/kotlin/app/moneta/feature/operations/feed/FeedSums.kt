package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.rates.Conversion
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/** A money flow to sum: spending (expense, given debt) or income (income, received debt); transfers are neither. */
internal data class MoneyFlow(val money: Money, val date: LocalDate, val income: Boolean)

/** Sums of the feed in the main currency: the day header, the «Ждут «Провести»» block and the filter total. */
internal class FeedSums(private val mainCurrency: CurrencyCode?, private val rates: FeedRates?) {

    /** A sum in one currency; [approximate] — something was converted or had no rate and was left out. */
    data class Total(val money: Money, val approximate: Boolean)

    fun moneyFlow(operation: Operation, accounts: Map<AccountId, Account>): MoneyFlow? {
        fun money(id: AccountId, minor: Long): Money? = accounts[id]?.let { Money(minor, it.currency) }
        return when (val details = operation.details) {
            is OperationDetails.Expense -> money(details.accountId, details.amountMinor)?.let { MoneyFlow(it, operation.date, income = false) }
            is OperationDetails.Income -> money(details.accountId, details.amountMinor)?.let { MoneyFlow(it, operation.date, income = true) }
            is OperationDetails.Debt -> money(details.accountId, details.amountMinor)
                ?.let { MoneyFlow(it, operation.date, income = details.direction == DebtDirection.RECEIVED) }
            is OperationDetails.Transfer -> null
        }
    }

    /** The total of [flows]; `null` when there is nothing to sum or no currency to sum in. */
    fun total(flows: List<MoneyFlow>): Total? {
        if (flows.isEmpty()) return null
        val target = mainCurrency ?: flows.map { it.money.currency }.distinct().singleOrNull() ?: return null
        var sum = 0L
        var counted = 0
        var approximate = false
        flows.forEach { flow ->
            if (flow.money.currency == target) {
                sum += flow.money.amountMinor
                counted++
            } else {
                approximate = true
                val converted = rates?.invoke(flow.money, target, flow.date) as? Conversion.Converted
                if (converted != null) {
                    sum += converted.result.amountMinor
                    counted++
                }
            }
        }
        // Nothing had a rate: «≈ −0 ֏» would say there was no spending.
        if (counted == 0) return null
        return Total(Money(sum, target), approximate)
    }

    /** «−12 400 ֏»; a converted one is rounded to whole units with `≈`, as the second line of a row. */
    fun text(total: Total, sign: AmountSign): String {
        val amount = formatAmount(total.money, sign, wholeUnits = total.approximate)
        return if (total.approximate) "≈ $amount" else amount
    }

    /** The spending of the day for its header; `null` for a day without spending. */
    fun dayTotal(operations: List<Operation>, accounts: Map<AccountId, Account>): String? =
        total(operations.mapNotNull { moneyFlow(it, accounts) }.filter { !it.income })?.let { text(it, AmountSign.Minus) }

    /** «−118 600 ֏», «−X · +Y ֏» with income; `null` when nothing counts. */
    fun filterTotal(operations: List<Operation>, accounts: Map<AccountId, Account>): String? {
        val flows = operations.mapNotNull { moneyFlow(it, accounts) }
        val spent = total(flows.filter { !it.income })?.let { text(it, AmountSign.Minus) }
        val received = total(flows.filter { it.income })?.let { text(it, AmountSign.Plus) }
        return listOfNotNull(spent, received).joinToString(" · ").ifEmpty { null }
    }
}

/**
 * The «конверт −3 200 ֏» line: for every envelope below zero in a month, the latest expense from a budget account in
 * that envelope and month carries it. [operations] are newest first, as the repository gives them; [overspent] —
 * from `BudgetService.observeOverspent`. Operations after [today] are not counted by the budget and are left out; so
 * are spending without a category (the «Без категории» counter) and given debts (their row is not an envelope's).
 */
internal object EnvelopeAlerts {
    fun of(
        operations: List<Operation>,
        accounts: Map<AccountId, Account>,
        overspent: Map<YearMonth, Map<CategoryId, Money>>,
        today: LocalDate,
    ): Map<OperationId, Money> {
        if (overspent.isEmpty()) return emptyMap()
        val seen = HashSet<Pair<YearMonth, CategoryId>>()
        val result = HashMap<OperationId, Money>()
        operations.forEach { operation ->
            if (operation.date > today) return@forEach
            val details = operation.details as? OperationDetails.Expense ?: return@forEach
            val categoryId = details.categoryId ?: return@forEach
            if (accounts[details.accountId]?.inBudget != true) return@forEach
            val month = operation.date.yearMonth
            val available = overspent[month]?.get(categoryId) ?: return@forEach
            if (seen.add(month to categoryId)) result[operation.id] = available
        }
        return result
    }
}
