package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.format.formatRate
import app.moneytracker.core.designsystem.mapping.bankNameGenitive
import app.moneytracker.core.designsystem.mapping.usesRateAm
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.rates.Prefill
import app.moneytracker.core.rates.PrefillDirection
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

private const val NBSP = ' '
/** Below one the rate is written with four decimals, like in the calculator. */
private const val SMALL_RATE_DECIMALS = 4

private val USD = CurrencyCode("USD")
private val AMD = CurrencyCode("AMD")
private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

/**
 * The line under the original amount: where the amount in the account currency came from. [rateAm] — the line ends with
 * the link «по данным rate.am». [resetText] — the clickable «вернуть …» after the text.
 */
internal data class SourceLine(val icon: String, val text: String, val rateAm: Boolean = false, val resetText: String? = null)

internal object ConversionText {

    /** Rate per unit of the original currency written from the two amounts: `1 $ = 389,00 ֏`; `null` if not computable. */
    fun rateText(original: Money, accountAmount: Money): String? {
        if (original.amountMinor <= 0 || accountAmount.amountMinor <= 0) return null
        val numerator = multiplyOrNull(accountAmount.amountMinor, pow10(CurrencyMinorUnits.of(original.currency))) ?: return null
        val denominator = multiplyOrNull(original.amountMinor, pow10(CurrencyMinorUnits.of(accountAmount.currency))) ?: return null
        val rate = try {
            FixedDecimal.ofRatio(numerator, denominator)
        } catch (_: ArithmeticException) {
            return null
        }
        val decimals = if (rate.scaled < FixedDecimal.parse("1").scaled) SMALL_RATE_DECIMALS else 2
        return "1$NBSP${currencySymbol(original.currency)} = ${formatRate(rate, decimals)}$NBSP${currencySymbol(accountAmount.currency)}"
    }

    fun sourceLine(prefill: Prefill, original: Money, account: Account, opDate: LocalDate, today: LocalDate, direction: PrefillDirection): SourceLine {
        val rate = rateText(original, prefill.amount)
        val date = dayMonth(prefill.rateDate)
        val bank = prefill.bank
        if (bank != null) {
            val (kind, kindDative) = when (prefill.bankRateType) {
                BankRateType.CARD -> "карточный" to "карточному"
                BankRateType.NONCASH -> "безналичный" to "безналичному"
                else -> "наличный" to "наличному"
            }
            val rateWord = if (direction == PrefillDirection.INCOME) "курс покупки" else "курс"
            val tail = if (original.currency == USD) {
                "$kind $rateWord ${bankNameGenitive(bank)} на $date"
            } else {
                val oc = currencySymbol(original.currency)
                val visa = if (prefill.visaMarkup) " + 2 % Visa" else ""
                val viaRate = if (direction == PrefillDirection.INCOME) "курсу покупки" else "курсу"
                "$oc → \$ по ЦБ$visa, \$ → ${currencySymbol(account.currency)} по $kindDative $viaRate ${bankNameGenitive(bank)}"
            }
            return SourceLine("account_balance", join(rate, tail), rateAm = usesRateAm(bank))
        }
        val base = when {
            prefill.source == ConversionSource.MARKET -> "рыночный курс"
            account.currency != AMD -> "курс ЦБ Армении (кросс через ${currencySymbol(AMD)})"
            else -> "курс ЦБ Армении"
        }
        val reason = when {
            account.currency != AMD -> ""
            account.rateBank == null -> " — у счёта не задан банк"
            opDate < today.minus(DatePeriod(days = 1)) -> " — курса банка за прошлые дни нет"
            else -> " — курса банка ещё нет"
        }
        return SourceLine("sync", join(rate, "$base на $date$reason"))
    }

    fun manualLine(prefillAmount: Money?): SourceLine = SourceLine(
        icon = "edit",
        text = "Правлено вручную",
        resetText = prefillAmount?.let { "вернуть ${formatAmount(it, AmountSign.None)}" },
    )

    /** An untouched saved operation: the rate is read back from its two amounts. */
    fun storedLine(original: Money, accountAmount: Money, source: ConversionSource, opDate: LocalDate, rateBank: Bank? = null): SourceLine {
        val rate = rateText(original, accountAmount)
        val date = dayMonth(opDate)
        return when (source) {
            ConversionSource.MANUAL -> manualLine(null)
            ConversionSource.IMPORT -> SourceLine("download", join(rate, "суммы из выписки, без пересчёта"))
            ConversionSource.BANK_CARD -> SourceLine("account_balance", join(rate, "карточный курс банка на $date"), rateAm = rateAm(rateBank))
            ConversionSource.BANK_NONCASH -> SourceLine("account_balance", join(rate, "безналичный курс банка на $date"), rateAm = rateAm(rateBank))
            ConversionSource.CBA -> SourceLine("sync", join(rate, "курс ЦБ Армении на $date"))
            ConversionSource.MARKET -> SourceLine("sync", join(rate, "рыночный курс на $date"))
        }
    }

    fun missingRateLine(currency: CurrencyCode, date: LocalDate): SourceLine =
        SourceLine("sync_problem", "Курса ${currencySymbol(currency)} на ${dayMonth(date)} нет — введите сумму в валюте счёта")

    fun failedLine(): SourceLine = SourceLine("sync_problem", "Не удалось получить курс — введите сумму в валюте счёта")

    fun loadingLine(): SourceLine = SourceLine("sync", "Ищем курс…")

    private fun rateAm(bank: Bank?): Boolean = bank != null && usesRateAm(bank)

    private fun join(rate: String?, tail: String): String = if (rate == null) tail else "$rate · $tail"

    private fun dayMonth(date: LocalDate): String = "${date.day} ${monthsGenitive[date.month.ordinal]}"

    private fun pow10(power: Int): Long {
        var result = 1L
        repeat(power) { result *= 10 }
        return result
    }

    private fun multiplyOrNull(a: Long, b: Long): Long? = if (a > Long.MAX_VALUE / b) null else a * b
}
