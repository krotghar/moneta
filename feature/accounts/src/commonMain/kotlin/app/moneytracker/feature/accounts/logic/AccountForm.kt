package app.moneytracker.feature.accounts.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.account.LoanTerms
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate

/** Currencies offered under the currency field. */
internal val SUGGESTED_CURRENCIES = listOf("AMD", "USD", "EUR", "RUB", "GEL")

enum class AccountFormError(val text: String) {
    EmptyName("Введите название счёта"),
    BadCurrency("Валюта — три латинские буквы, например AMD"),
    BadBalance("Начальный остаток — число, например 1500,50"),
}

sealed interface AccountFormResult {
    data class Valid(val input: AccountInput) : AccountFormResult
    data class Invalid(val errors: List<AccountFormError>) : AccountFormResult
}

/** Text state of the account form; [loanTerms] are kept as they are (editing them is a later task). */
data class AccountForm(
    val name: String,
    val type: AccountType,
    val currency: String,
    val startBalance: String,
    val startDate: LocalDate,
    val inBudget: Boolean,
    val archived: Boolean,
    val loanTerms: LoanTerms?,
) {
    fun validate(): AccountFormResult {
        val errors = mutableListOf<AccountFormError>()
        if (name.trim().isEmpty()) errors += AccountFormError.EmptyName
        val code = currency.trim().uppercase()
        val currencyCode = if (CURRENCY_PATTERN.matches(code)) CurrencyCode(code) else null
        if (currencyCode == null) errors += AccountFormError.BadCurrency
        val balanceText = startBalance.filterNot { it.isWhitespace() || it == '\u2060' }.replace(',', '.')
        val balanceMinor = if (currencyCode == null) {
            null
        } else if (balanceText.isEmpty()) {
            0L
        } else {
            try {
                Money.ofDecimal(balanceText, currencyCode).amountMinor
            } catch (e: NumberFormatException) {
                null
            } catch (e: ArithmeticException) {
                null
            }
        }
        if (currencyCode != null && balanceMinor == null) errors += AccountFormError.BadBalance
        if (errors.isNotEmpty() || currencyCode == null || balanceMinor == null) return AccountFormResult.Invalid(errors)
        return AccountFormResult.Valid(
            AccountInput(
                name = name.trim(),
                type = type,
                currency = currencyCode,
                inBudget = inBudget,
                archived = archived,
                startBalanceMinor = balanceMinor,
                startDate = startDate,
                loanTerms = loanTerms,
            ),
        )
    }

    companion object {
        private val CURRENCY_PATTERN = Regex("[A-Z]{3}")

        fun blank(currency: CurrencyCode, today: LocalDate): AccountForm = AccountForm(
            name = "",
            type = AccountType.CARD,
            currency = currency.value,
            startBalance = "",
            startDate = today,
            inBudget = true,
            archived = false,
            loanTerms = null,
        )

        fun of(account: Account): AccountForm = AccountForm(
            name = account.name,
            type = account.type,
            currency = account.currency.value,
            startBalance = account.startBalance.toDecimalString().replace('.', ','),
            startDate = account.startDate,
            inBudget = account.inBudget,
            archived = account.archived,
            loanTerms = account.loanTerms,
        )
    }
}

internal fun Account.toInput(inBudget: Boolean = this.inBudget, archived: Boolean = this.archived): AccountInput =
    AccountInput(
        name = name,
        type = type,
        currency = currency,
        inBudget = inBudget,
        archived = archived,
        startBalanceMinor = startBalance.amountMinor,
        startDate = startDate,
        loanTerms = loanTerms,
    )
