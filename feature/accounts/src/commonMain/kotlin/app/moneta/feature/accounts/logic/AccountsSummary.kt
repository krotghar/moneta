package app.moneta.feature.accounts.logic

import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatRate
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.plan.progress
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.RateSource
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateTable
import kotlinx.datetime.LocalDate
import kotlin.math.abs

/** The goal bar under an account row: [fraction] is 0..1, [caption] is `67 % из 3 000 000`. */
data class GoalStripUi(val fraction: Float, val caption: String)

data class AccountItem(
    val id: AccountId,
    val name: String,
    val subtitle: String,
    val icon: String,
    val balance: Money,
    /** Balance in the main currency for a foreign-currency account whose rate is known. */
    val converted: Money?,
    val offBudgetLabel: Boolean,
    val goal: GoalStripUi? = null,
)

data class AccountGroup(val total: Money, val items: List<AccountItem>)

/**
 * Debts in the main currency over the open balances of people (those the user owes count in [iOwe]); [net] is
 * [owedToMe] − [iOwe]. The names are up to three, then «и ещё N». [allSettled]: there are debt operations, but every
 * person is settled. A balance without a rate stays out of the sums, its currency lands in `missingRates`.
 */
data class DebtsGroup(
    val owedToMe: Money,
    val iOwe: Money,
    val net: Money,
    val namesOwedToMe: String,
    val namesIOwe: String,
    val allSettled: Boolean,
)

data class AccountsSummary(
    val total: Money,
    val inBudget: AccountGroup,
    val offBudget: AccountGroup,
    val hidden: List<AccountItem>,
    val missingRates: Set<CurrencyCode>,
    val ratesCaption: String?,
    /** `null` while there are no debt operations. */
    val debts: DebtsGroup? = null,
)

internal object AccountsSummaryBuilder {

    /**
     * Totals of the accounts screen in [main]. Archived accounts go to `hidden` and stay out of every total;
     * an account without a rate stays out of the totals and its currency lands in `missingRates`.
     */
    fun compute(
        accounts: List<Account>,
        balances: Map<AccountId, Money>,
        main: CurrencyCode,
        rates: RateTable,
        today: LocalDate,
        debts: List<DebtPerson> = emptyList(),
    ): AccountsSummary {
        val usedRates = linkedMapOf<CurrencyCode, ExchangeRate>()
        val missing = linkedSetOf<CurrencyCode>()
        val inBudget = mutableListOf<AccountItem>()
        val offBudget = mutableListOf<AccountItem>()
        val hidden = mutableListOf<AccountItem>()
        var inBudgetTotal = Money.zero(main)
        var offBudgetTotal = Money.zero(main)

        for (account in accounts) {
            val balance = balances[account.id] ?: account.startBalance
            var converted: Money? = null
            var inMain: Money? = if (account.currency == main) balance else null
            if (account.currency != main) {
                when (val conversion = rates.convert(balance, main, today)) {
                    is Conversion.Converted -> {
                        converted = conversion.result
                        inMain = conversion.result
                        if (!account.archived) conversion.rates.forEach { usedRates[it.base] = it }
                    }
                    is Conversion.MissingRate -> if (!account.archived) missing += conversion.currency
                }
            }
            val item = AccountItem(
                id = account.id,
                name = account.name,
                subtitle = accountSubtitle(account),
                icon = account.type.iconName(),
                balance = balance,
                converted = converted,
                offBudgetLabel = !account.inBudget,
                goal = account.goal?.let {
                    GoalStripUi(progress(balance.amountMinor, it).percent / 100f, goalStripCaption(balance.amountMinor, it, account.currency))
                },
            )
            when {
                account.archived -> hidden += item
                account.inBudget -> {
                    inBudget += item
                    if (inMain != null) inBudgetTotal += inMain
                }
                else -> {
                    offBudget += item
                    if (inMain != null) offBudgetTotal += inMain
                }
            }
        }
        val debtsGroup = debtsGroup(debts, main, rates, today, usedRates, missing)
        return AccountsSummary(
            total = inBudgetTotal + offBudgetTotal,
            inBudget = AccountGroup(inBudgetTotal, inBudget),
            offBudget = AccountGroup(offBudgetTotal, offBudget),
            hidden = hidden,
            missingRates = missing,
            ratesCaption = ratesCaption(usedRates.values.sortedBy { it.base.value }, today),
            debts = debtsGroup,
        )
    }

    private fun debtsGroup(
        people: List<DebtPerson>,
        main: CurrencyCode,
        rates: RateTable,
        today: LocalDate,
        usedRates: MutableMap<CurrencyCode, ExchangeRate>,
        missing: MutableSet<CurrencyCode>,
    ): DebtsGroup? {
        if (people.isEmpty()) return null
        var owed = Money.zero(main)
        var owe = Money.zero(main)
        val owedNames = mutableListOf<String>()
        val oweNames = mutableListOf<String>()
        for (person in people) {
            for (balance in person.balances.filter { it.saldoMinor != 0L }) {
                val amount = Money(abs(balance.saldoMinor), balance.currency)
                val inMain = if (balance.currency == main) {
                    amount
                } else {
                    when (val conversion = rates.convert(amount, main, today)) {
                        is Conversion.Converted -> {
                            conversion.rates.forEach { usedRates[it.base] = it }
                            conversion.result
                        }
                        is Conversion.MissingRate -> {
                            missing += conversion.currency
                            null
                        }
                    }
                }
                val names = if (balance.saldoMinor > 0) owedNames else oweNames
                if (person.name !in names) names += person.name
                if (inMain != null) if (balance.saldoMinor > 0) owed += inMain else owe += inMain
            }
        }
        return DebtsGroup(
            owedToMe = owed,
            iOwe = owe,
            net = owed - owe,
            namesOwedToMe = namesLine(owedNames),
            namesIOwe = namesLine(oweNames),
            allSettled = owedNames.isEmpty() && oweNames.isEmpty(),
        )
    }

    /** Up to three names, the rest as «и ещё N». */
    internal fun namesLine(names: List<String>): String =
        if (names.size <= MAX_NAMES) names.joinToString(", ") else names.take(MAX_NAMES).joinToString(", ") + " и ещё ${names.size - MAX_NAMES}"

    private const val MAX_NAMES = 3

    private fun ratesCaption(used: List<ExchangeRate>, today: LocalDate): String? {
        if (used.isEmpty()) return null
        val source = if (used.all { it.source == RateSource.CBA }) "Курсы ЦБ Армении" else "Курсы"
        val date = longDate(used.maxOf { it.date }, today)
        val rates = used.joinToString(" · ") {
            "1\u00A0${currencySymbol(it.base)} = ${formatRate(it.rate)}\u00A0${currencySymbol(it.quote)}"
        }
        return "$source на $date · $rates"
    }
}
