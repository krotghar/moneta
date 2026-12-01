package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BankRateRepository
import app.moneytracker.core.rates.BankRatesRefresher
import app.moneytracker.core.rates.BankRefreshResult
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.core.rates.source.OfficialRatesSource
import app.moneytracker.core.rates.source.RatesSourceException
import app.moneytracker.core.rates.source.bank.BankRatesSource
import app.moneytracker.core.rates.source.bank.FetchedBankRate
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

/**
 * [sources] go in order of preference: a bank's own API first, the aggregator after it, so the aggregator is asked
 * only for the banks the earlier sources did not give.
 */
internal class DefaultBankRatesRefresher(
    private val sources: List<BankRatesSource>,
    private val official: OfficialRatesSource,
    private val accounts: AccountRepository,
    private val repository: BankRateRepository,
    private val clock: Clock,
) : BankRatesRefresher {
    private val mutex = Mutex()

    override suspend fun refresh(): BankRefreshResult = mutex.withLock { download(banksInUse()) }

    override suspend fun refreshIfStale(): BankRefreshResult = mutex.withLock {
        val banks = banksInUse()
        val today = RatesCalendar.today(clock)
        val stale = banks.filter { repository.latestSnapshotDate(it, today, today) == null }.toSet()
        if (banks.isNotEmpty() && stale.isEmpty()) BankRefreshResult.UpToDate else download(stale)
    }

    private suspend fun banksInUse(): Set<Bank> =
        accounts.observeAccounts(includeArchived = false).first().mapNotNull { it.rateBank }.toSet()

    private suspend fun download(banks: Set<Bank>): BankRefreshResult {
        if (banks.isEmpty()) return BankRefreshResult.NothingToTrack
        val reference = try {
            official.latest().rates.associate { it.currency to it.perUnit }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return BankRefreshResult.Failed(e)
        }
        val today = RatesCalendar.today(clock)
        val now = clock.now()
        val saved = mutableSetOf<Bank>()
        val errors = mutableMapOf<Bank, Throwable>()
        var rejected = 0
        for (source in sources) {
            val wanted = (banks - saved).intersect(source.banks)
            if (wanted.isEmpty()) continue
            val fetched = try {
                source.fetch(wanted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                wanted.forEach { errors[it] = e }
                continue
            }
            for ((bank, rows) in fetched.filter { it.bank in wanted }.groupBy { it.bank }) {
                val checked = rows.map { it.checkedAgainst(reference) }
                rejected += checked.sumOf { it.second }
                val sane = checked.mapNotNull { (rate, _) -> rate }
                if (sane.isEmpty()) continue
                repository.saveSnapshot(
                    today,
                    sane.map { BankRate(today, bank, it.type, it.currency, it.buy, it.sell, now) },
                )
                saved += bank
                errors -= bank
            }
            (wanted - saved).forEach { bank ->
                if (bank !in errors) errors[bank] = RatesSourceException("No usable rates of $bank")
            }
        }
        return BankRefreshResult.Updated(saved, errors.filterKeys { it !in saved }, rejected)
    }
}

/**
 * Drops a side that differs from the official rate by more than [MAX_DEVIATION_PERCENT] % — rate.am shows ruble
 * rates in place of the dollar for some banks — and the rate of a currency the official source does not quote.
 * Returns the rate left (`null` when both sides are gone) and the number of dropped sides.
 */
private fun FetchedBankRate.checkedAgainst(reference: Map<CurrencyCode, FixedDecimal>): Pair<FetchedBankRate?, Int> {
    val official = reference[currency]
    val buyOk = buy?.takeIf { official != null && it.isNear(official) }
    val sellOk = sell?.takeIf { official != null && it.isNear(official) }
    val dropped = (if (buy != null && buyOk == null) 1 else 0) + (if (sell != null && sellOk == null) 1 else 0)
    val rate = if (buyOk == null && sellOk == null) null else copy(buy = buyOk, sell = sellOk)
    return rate to dropped
}

/** In [BigInteger]: a garbage value of millions of drams would overflow `Long` in `difference × 100`. */
private fun FixedDecimal.isNear(official: FixedDecimal): Boolean {
    val difference = (BigInteger.fromLong(scaled) - BigInteger.fromLong(official.scaled)).abs()
    return difference * BigInteger.fromLong(100) <= BigInteger.fromLong(official.scaled) * BigInteger.fromLong(MAX_DEVIATION_PERCENT)
}

private const val MAX_DEVIATION_PERCENT = 5L
