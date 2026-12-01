package app.moneytracker.core.rates

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import kotlinx.datetime.LocalDate

/** An expense is converted by the bank's `sell` rate (the bank sells the currency), an income by `buy`. */
enum class PrefillDirection { EXPENSE, INCOME }

/**
 * [amount] is in the account currency. [source] is one of `BANK_CARD`, `BANK_NONCASH`, `CBA`, `MARKET`. [bank] and
 * [bankRateType] are set for a bank rate, [rateDate] is the date of the bank snapshot or of the latest official rate
 * used. [visaMarkup] — the 2 % Visa markup was added to the conversion of a non-USD purchase.
 */
data class Prefill(
    val amount: Money,
    val source: ConversionSource,
    val bank: Bank?,
    val bankRateType: BankRateType?,
    val rateDate: LocalDate,
    val visaMarkup: Boolean,
)

sealed interface PrefillResult {
    data class Ready(val prefill: Prefill) : PrefillResult

    /** No rate of [currency] on or before [date], even after trying to download it. */
    data class MissingRate(val currency: CurrencyCode, val date: LocalDate) : PrefillResult
}

/**
 * The amount in the account currency for a purchase or income in another currency — a suggestion the user corrects
 * by the bank's statement. Repeats how Armenian banks charge a card: an AMD account with a bank set converts by that
 * bank's card rate, or its non-cash rate when the bank publishes no card rate, for today and yesterday; a non-USD
 * currency goes to USD by the official cross rate first (×1.02 for a Visa expense). An earlier date uses the bank's
 * snapshot of that day if the app saved one. Everything else — no bank, no snapshot, an account not in AMD — uses the
 * official cross rate of the date, downloading it if it is not stored.
 */
interface AmountPrefill {
    /** Throws `DomainException.NotFound` for an unknown account, `InvalidInput` for [original] in its currency. */
    suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult
}
