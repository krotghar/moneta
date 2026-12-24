package app.moneta.server.rates

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.source.MarketRatesSource
import app.moneta.core.rates.source.OfficialRatesSource
import app.moneta.core.rates.source.bank.BankRatesSource
import app.moneta.core.rates.source.bank.checkedAgainst
import app.moneta.server.db.Db
import app.moneta.server.millis
import app.moneta.sync.protocol.api.OfficialRateSource
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import org.slf4j.LoggerFactory
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class RatesSources(
    val official: OfficialRatesSource,
    val market: MarketRatesSource,
    val banks: List<BankRatesSource>,
)

/** Ежедневная загрузка курсов ЦБ, рыночных (для валют счетов семей) и банков. Ошибки источников не валят сервер. */
class RatesJob(
    private val sources: RatesSources,
    private val repository: RatesRepository,
    private val db: Db,
    private val clock: Clock,
    historyPause: Duration = 5.seconds,
) {
    private val log = LoggerFactory.getLogger(RatesJob::class.java)
    private val history = RatesHistory(sources.official, repository, db, clock, historyPause)

    /** Один заход: сначала свежие курсы, потом история. Сбой одного не отменяет другое. */
    suspend fun cycle() {
        try {
            refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Rates refresh failed: {}", e.message)
        }
        try {
            history.load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Rates history stopped: {}, will continue later", e.message)
        }
    }

    suspend fun refresh() {
        val now = clock.millis()
        val today = RatesCalendar.today(clock)

        val reference = refreshOfficial(today, now)
        refreshMarket(reference?.keys, now)
        if (reference != null) refreshBanks(reference, RatesRepository.toIso(today), now)
    }

    /** Курсы ЦБ на последнюю дату ответа или `null`, если ЦБ недоступен. */
    private suspend fun refreshOfficial(
        today: kotlinx.datetime.LocalDate,
        now: Long,
    ): Map<CurrencyCode, app.moneta.core.model.money.FixedDecimal>? {
        val snapshot = try {
            sources.official.latest()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Official rates unavailable: {}", e.message)
            return null
        }
        val history = try {
            // История нужна, пока у каждой котируемой валюты самая ранняя дата ЦБА не уйдёт глубже ~месяца: сбой загрузки
            // повторится в следующий заход.
            val earliest = db.inTx { repository.earliestCbaDates(it) }
            val enough = today.minus(DatePeriod(days = HISTORY_ENOUGH_DAYS))
            if (snapshot.rates.any { rate -> earliest[rate.currency.value].let { it == null || it > enough } }) {
                sources.official.range(snapshot.rates.map { it.currency }.toSet(), today.minus(DatePeriod(days = HISTORY_DAYS)), today)
            } else {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Official rates history unavailable: {}", e.message)
            emptyList()
        }
        db.inTx { c ->
            for (rate in history + snapshot.rates) {
                repository.upsertOfficial(c, RatesRepository.toIso(rate.date), rate.currency.value, rate.perUnit.scaled, OfficialRateSource.CBA, now)
            }
        }
        return snapshot.rates.associate { it.currency to it.perUnit }
    }

    private suspend fun refreshMarket(officialCurrencies: Set<CurrencyCode>?, now: Long) {
        val wanted = db.inTx { repository.accountCurrencies(it) }.filter { code ->
            officialCurrencies == null || CurrencyCode(code) !in officialCurrencies
        }
        for (code in wanted) {
            try {
                val rate = sources.market.latest(CurrencyCode(code))
                db.inTx { c ->
                    repository.upsertOfficial(c, RatesRepository.toIso(rate.date), code, rate.perUnit.scaled, OfficialRateSource.MARKET, now)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Market rate of {} unavailable: {}", code, e.message)
            }
        }
    }

    private suspend fun refreshBanks(
        reference: Map<CurrencyCode, app.moneta.core.model.money.FixedDecimal>,
        date: String,
        now: Long,
    ) {
        val saved = mutableSetOf<app.moneta.core.model.rate.Bank>()
        for (source in sources.banks) {
            val wanted = (app.moneta.core.model.rate.Bank.entries.toSet() - saved).intersect(source.banks)
            if (wanted.isEmpty()) continue
            val fetched = try {
                source.fetch(wanted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Bank rates source failed: {}", e.message)
                continue
            }
            for ((bank, rows) in fetched.filter { it.bank in wanted }.groupBy { it.bank }) {
                val sane = rows.mapNotNull { it.checkedAgainst(reference).first }
                if (sane.isEmpty()) continue
                val dbRows = sane.map { BankRateRow(it.type.name, it.currency.value, it.buy?.scaled, it.sell?.scaled) }
                db.inTx { repository.replaceBankSnapshot(it, date, bank.name, dbRows, now) }
                saved += bank
            }
        }
    }

    private companion object {
        const val HISTORY_DAYS = 30
        const val HISTORY_ENOUGH_DAYS = 25
    }
}
