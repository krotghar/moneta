package app.moneytracker.feature.accounts.logic

import app.moneytracker.core.designsystem.component.iconName
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.formatRate
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.Conversion
import app.moneytracker.core.rates.RateTable
import kotlinx.datetime.LocalDate

data class AccountItem(
    val id: AccountId,
    val name: String,
    val subtitle: String,
    val icon: String,
    val balance: Money,
    /** Balance in the main currency for a foreign-currency account whose rate is known. */
    val converted: Money?,
    val offBudgetLabel: Boolean,
)

data class AccountGroup(val total: Money, val items: List<AccountItem>)

data class AccountsSummary(
    val total: Money,
    val inBudget: AccountGroup,
    val offBudget: AccountGroup,
    val hidden: List<AccountItem>,
    val missingRates: Set<CurrencyCode>,
    val ratesCaption: String?,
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
        return AccountsSummary(
            total = inBudgetTotal + offBudgetTotal,
            inBudget = AccountGroup(inBudgetTotal, inBudget),
            offBudget = AccountGroup(offBudgetTotal, offBudget),
            hidden = hidden,
            missingRates = missing,
            ratesCaption = ratesCaption(usedRates.values.sortedBy { it.base.value }, today),
        )
    }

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
