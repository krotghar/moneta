package app.moneytracker.feature.accounts.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.account.LoanTerms
import app.moneytracker.core.model.account.PaymentSystem
import app.moneytracker.core.model.account.countsInSavingsByDefault
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.Bank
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

/**
 * The card scheme chips of the form. The model keeps only Visa and Mastercard, so [Other] and [None] are both stored
 * as «not set».
 */
enum class PaymentChoice { None, Visa, Mastercard, Other }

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
    /** The bank whose rate converts purchases in another currency; only a card has it. */
    val rateBank: Bank? = null,
    val paymentChoice: PaymentChoice = PaymentChoice.None,
    /** `null` means «by type»: the account follows the selected type until the switch is touched. */
    val countInSavings: Boolean? = null,
) {
    fun savingsOn(): Boolean = countInSavings ?: type.countsInSavingsByDefault()

    /** Bank and payment system to store: only a card has them, any other type converts by the official rate. */
    fun rateSettings(): Pair<Bank?, PaymentSystem?> {
        if (type != AccountType.CARD) return null to null
        val system = when (paymentChoice) {
            PaymentChoice.Visa -> PaymentSystem.VISA
            PaymentChoice.Mastercard -> PaymentSystem.MASTERCARD
            PaymentChoice.Other, PaymentChoice.None -> null
        }
        return rateBank to system
    }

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
            countInSavings = account.countInSavings,
            rateBank = account.rateBank,
            paymentChoice = when (account.paymentSystem) {
                PaymentSystem.VISA -> PaymentChoice.Visa
                PaymentSystem.MASTERCARD -> PaymentChoice.Mastercard
                null -> PaymentChoice.None
            },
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
