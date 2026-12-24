package app.moneta.server.rates

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.source.OfficialRatesSource
import app.moneta.server.db.Db
import app.moneta.server.millis
import app.moneta.sync.protocol.api.OfficialRateSource
import kotlinx.coroutines.delay
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.slf4j.LoggerFactory
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Курсы ЦБ назад до самой ранней даты, где семьям нужен валютный курс. Состояние — сами данные: граница валюты это
 * её самая ранняя дата, порция не длиннее года пишется одной транзакцией.
 */
class RatesHistory(
    private val official: OfficialRatesSource,
    private val repository: RatesRepository,
    private val db: Db,
    private val clock: Clock,
    private val pause: Duration = 5.seconds,
) {
    private val log = LoggerFactory.getLogger(RatesHistory::class.java)

    /** Догружает историю назад до нужной даты; сбой источника пробрасывается, следующий заход продолжит с того же места. */
    suspend fun load() {
        val need = db.inTx { repository.historyNeed(it, quoted = repository.earliestCbaDates(it).keys) } ?: return
        // Запас в 31 день перекрывает выходные и праздники, округление до года не выдаёт дату операции.
        val target = maxOf(
            RatesCalendar.OFFICIAL_HISTORY_START,
            LocalDate(need.earliest.minus(DatePeriod(days = MARGIN_DAYS)).year, 1, 1),
        )
        // Первый рабочий день года — не 1 января.
        val reached = target.plus(DatePeriod(days = TOLERANCE_DAYS))
        val stopped = mutableSetOf<String>()
        var started = false
        var requests = 0
        while (true) {
            val earliest = db.inTx { repository.earliestCbaDates(it) }
            val pending = (need.currencies - stopped)
                .mapNotNull { code -> earliest[code]?.takeIf { it > reached }?.let { code to it } }
                .toMap()
            if (pending.isEmpty()) break
            if (!started) {
                log.info("Rates history: loading back to {} for {}", target, pending.keys.sorted().joinToString(","))
                started = true
            }
            val to = pending.values.max().minus(DatePeriod(days = 1))
            val from = maxOf(target, to.minus(DatePeriod(years = 1)).plus(DatePeriod(days = 1)))
            // Остаток порции короче допуска может целиком прийтись на выходные, и пустой ответ остановил бы валюту зря.
            val asked = pending.filterValues { it > from.plus(DatePeriod(days = TOLERANCE_DAYS)) }
            // Ежедневное обновление идёт в той же корутине и не должно ждать долгую догрузку.
            if (requests == MAX_REQUESTS) {
                log.info("Rates history: {} requests made, will continue later", requests)
                return
            }
            requests++
            delay(pause)
            val rows = official.range(asked.keys.map { CurrencyCode(it) }.toSet(), from, to)
                .filter { it.currency.value in asked && it.date in from..to }
            val now = clock.millis()
            db.inTx { c ->
                for (rate in rows) {
                    repository.upsertOfficial(c, RatesRepository.toIso(rate.date), rate.currency.value, rate.perUnit.scaled, OfficialRateSource.CBA, now)
                }
            }
            log.info("Rates history: {}..{} saved, {} rows", from, to, rows.size)
            // Перешагнув пустой год, объявили бы дыру загруженной.
            stopped += asked.filter { (code, border) -> rows.none { it.currency.value == code && it.date < border } }.keys
        }
        if (started) log.info("Rates history: done")
    }

    private companion object {
        const val MARGIN_DAYS = 31
        const val TOLERANCE_DAYS = 15
        const val MAX_REQUESTS = 40
    }
}
