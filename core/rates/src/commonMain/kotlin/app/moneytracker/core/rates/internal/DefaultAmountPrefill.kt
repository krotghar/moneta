package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.PaymentSystem
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BankRateRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.AmountPrefill
import app.moneytracker.core.rates.Prefill
import app.moneytracker.core.rates.PrefillDirection
import app.moneytracker.core.rates.PrefillResult
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.core.rates.RatesCalendar.AMD
import app.moneytracker.core.rates.RatesHistoryLoader
import app.moneytracker.core.rates.source.MarketRatesSource
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

internal class DefaultAmountPrefill(
    private val accounts: AccountRepository,
    private val bankRates: BankRateRepository,
    private val rates: ExchangeRateRepository,
    private val history: RatesHistoryLoader,
    private val market: MarketRatesSource,
    private val store: RateStore,
    private val clock: Clock,
) : AmountPrefill {

    override suspend fun prefill(
        accountId: AccountId,
        original: Money,
        date: LocalDate,
        direction: PrefillDirection,
    ): PrefillResult {
        val account = accounts.observeAccount(accountId).first()
            ?: throw DomainException.NotFound("Account", accountId.value.toString())
        if (original.currency == account.currency) {
            throw DomainException.InvalidInput("Original amount must be in a currency other than the account's")
        }
        if (account.currency == AMD) {
            bankRate(account, date, direction)?.let { return byBank(original, date, direction, account, it) }
        }
        return byOfficial(original, account.currency, date)
    }

    /** Today's or yesterday's operation takes the newest snapshot of these two days, an older one — its own day. */
    private suspend fun bankRate(account: Account, date: LocalDate, direction: PrefillDirection): BankRate? {
        val bank = account.rateBank ?: return null
        val today = RatesCalendar.today(clock)
        val yesterday = today.minus(ONE_DAY)
        val snapshotDate = if (date >= yesterday) {
            bankRates.latestSnapshotDate(bank, yesterday, today)
        } else {
            bankRates.latestSnapshotDate(bank, date, date)
        } ?: return null
        val usd = bankRates.snapshot(bank, snapshotDate).filter { it.currency == USD && it.side(direction) != null }
        return usd.firstOrNull { it.type == BankRateType.CARD } ?: usd.firstOrNull { it.type == BankRateType.NONCASH }
    }

    private suspend fun byBank(
        original: Money,
        date: LocalDate,
        direction: PrefillDirection,
        account: Account,
        rate: BankRate,
    ): PrefillResult {
        val bankUsd = rate.side(direction)!!
        val source = if (rate.type == BankRateType.CARD) ConversionSource.BANK_CARD else ConversionSource.BANK_NONCASH
        if (original.currency == USD) {
            val amount = convert(original, AMD, numerator = listOf(bankUsd.scaled), denominator = listOf(SCALE_FACTOR))
            return PrefillResult.Ready(Prefill(amount, source, rate.bank, rate.type, rate.date, visaMarkup = false))
        }
        val originalRate = officialRate(original.currency, date) ?: return missing(original.currency, date)
        val usdRate = officialRate(USD, date) ?: return missing(USD, date)
        val markup = direction == PrefillDirection.EXPENSE && account.paymentSystem == PaymentSystem.VISA
        val amount = convert(
            original,
            AMD,
            numerator = listOf(originalRate.rate.scaled, bankUsd.scaled, if (markup) VISA_MARKUP_PERCENT else 100),
            denominator = listOf(usdRate.rate.scaled, SCALE_FACTOR, 100),
        )
        return PrefillResult.Ready(Prefill(amount, source, rate.bank, rate.type, rate.date, markup))
    }

    private suspend fun byOfficial(original: Money, target: CurrencyCode, date: LocalDate): PrefillResult {
        val sourceRate = if (original.currency == AMD) null else officialRate(original.currency, date) ?: return missing(original.currency, date)
        val targetRate = if (target == AMD) null else officialRate(target, date) ?: return missing(target, date)
        val used = listOfNotNull(sourceRate, targetRate)
        val amount = convert(
            original,
            target,
            numerator = listOf(sourceRate?.rate?.scaled ?: SCALE_FACTOR),
            denominator = listOf(targetRate?.rate?.scaled ?: SCALE_FACTOR),
        )
        val source = if (used.any { it.source == RateSource.MARKET }) ConversionSource.MARKET else ConversionSource.CBA
        return PrefillResult.Ready(Prefill(amount, source, null, null, used.maxOf { it.date }, visaMarkup = false))
    }

    /**
     * The stored rate on or before [date]; when there is none or it is older than [STALE_AFTER] (only the accounts'
     * currencies are downloaded daily), the official history of the last weeks is downloaded, and for today or
     * yesterday the market rate after it.
     */
    private suspend fun officialRate(currency: CurrencyCode, date: LocalDate): ExchangeRate? {
        val today = RatesCalendar.today(clock)
        val effective = minOf(date, today)
        val stored = stored(currency, effective)
        if (stored != null && stored.date >= effective.minus(STALE_AFTER)) return stored
        quietly { history.load(setOf(currency), effective.minus(HISTORY_WINDOW), effective) }
        val loaded = stored(currency, effective)
        if (loaded != null && loaded.date >= effective.minus(STALE_AFTER)) return loaded
        if (effective < today.minus(ONE_DAY)) return loaded
        // The market rate is dated today, also when it stands in for yesterday's.
        quietly { store.writeMarket(market.latest(currency)) }
        return stored(currency, today) ?: loaded
    }

    private suspend fun stored(currency: CurrencyCode, date: LocalDate): ExchangeRate? =
        rates.observeRateOnOrBefore(currency, AMD, date).first()

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Without the download the stored rate, if any, is used.
        }
    }

    private fun missing(currency: CurrencyCode, date: LocalDate) = PrefillResult.MissingRate(currency, date)

    private companion object {
        val USD = CurrencyCode("USD")
        val ONE_DAY = DatePeriod(days = 1)
        val STALE_AFTER = DatePeriod(days = 10)
        val HISTORY_WINDOW = DatePeriod(days = 30)
        val SCALE_FACTOR: Long = FixedDecimal.parse("1").scaled
        const val VISA_MARKUP_PERCENT = 102L
    }
}

private fun BankRate.side(direction: PrefillDirection): FixedDecimal? =
    if (direction == PrefillDirection.EXPENSE) sell else buy

/** `amount × Πnumerator / Πdenominator`, re-scaled from the minor units of the amount to those of [target], rounded once. */
private fun convert(amount: Money, target: CurrencyCode, numerator: List<Long>, denominator: List<Long>): Money {
    val top = numerator.fold(BigInteger.fromLong(amount.amountMinor)) { acc, it -> acc * BigInteger.fromLong(it) } *
        BigInteger.TEN.pow(CurrencyMinorUnits.of(target))
    val bottom = denominator.fold(BigInteger.TEN.pow(CurrencyMinorUnits.of(amount.currency))) { acc, it ->
        acc * BigInteger.fromLong(it)
    }
    val (quotient, remainder) = top.divrem(bottom)
    val rounded = when {
        remainder.abs() * BigInteger.TWO < bottom -> quotient
        top.isNegative -> quotient - BigInteger.ONE
        else -> quotient + BigInteger.ONE
    }
    return Money(rounded.longValue(exactRequired = true), target)
}
