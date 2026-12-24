package app.moneta.server.rates

import app.moneta.core.rates.RatesCalendar
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.ts
import app.moneta.sync.protocol.api.BankRateDto
import app.moneta.sync.protocol.api.OfficialRateDto
import app.moneta.sync.protocol.api.OfficialRateSource
import app.moneta.sync.protocol.api.RatesResponse
import kotlinx.datetime.LocalDate
import java.sql.Connection

class BankRateRow(val type: String, val currency: String, val buy: Long?, val sell: Long?)

/** Валюты, которым нужен курс, и самая ранняя дата среди всех семей. */
class HistoryNeed(val currencies: Set<String>, val earliest: LocalDate)

class RatesRepository(private val db: Db) {

    /**
     * Политика T8: MARKET не затирает CBA, CBA заменяет MARKET, одинаковое значение не пишется
     * (ревизия не растёт). Возвращает `true`, если строка записана.
     */
    fun upsertOfficial(c: Connection, date: String, currency: String, rate: Long, source: OfficialRateSource, fetchedAt: Long): Boolean =
        c.update(
            """insert into official_rate (date, currency, rate, source, fetched_at, revision)
               values (?::date, ?, ?, ?, ?, nextval('rates_revision_seq'))
               on conflict (date, currency) do update
               set rate = excluded.rate, source = excluded.source, fetched_at = excluded.fetched_at, revision = excluded.revision
               where (official_rate.source = 'MARKET' and excluded.source = 'CBA')
                  or (official_rate.source = excluded.source and official_rate.rate <> excluded.rate)""",
            date, currency, rate, source.name, ts(fetchedAt),
        ) > 0

    fun earliestCbaDates(c: Connection): Map<String, LocalDate> =
        c.query("select currency, min(date)::text from official_rate where source = 'CBA' group by currency") {
            it.getString(1) to LocalDate.parse(it.getString(2))
        }.toMap()

    /**
     * Где семьям нужен курс: операции и ненулевые стартовые остатки в валюте счёта и распределения бюджета не в
     * основной валюте семьи. Учитываются только строки, где одна из двух валют есть в [quoted]; операции раньше начала
     * архива ЦБ не учитываются. `null` — таких данных нет.
     */
    fun historyNeed(c: Connection, quoted: Set<String>): HistoryNeed? {
        // not materialized и свёртка операций по счёту до соединения держат запрос в долях секунды.
        val rows = c.query(
            """with live as not materialized (
                   select family_id, entity_type, record_id, fields from sync_record
                   where entity_type in ('ACCOUNT', 'OPERATION', 'BUDGET_ALLOCATION', 'SETTING') and fields->'deletedAt'->>'v' is null
               ), by_account as (
                   select family_id, account_id, min(date) as date from (
                       select family_id, fields->'outcomeAccountId'->>'v' as account_id, fields->'date'->>'v' as date
                       from live where entity_type = 'OPERATION' and fields->'date'->>'v' >= ?
                       union all
                       select family_id, fields->'incomeAccountId'->>'v', fields->'date'->>'v' from live
                       where entity_type = 'OPERATION' and fields->'date'->>'v' >= ?
                       union all
                       select family_id, record_id, fields->'startDate'->>'v' from live
                       where entity_type = 'ACCOUNT' and fields->'startBalance'->>'v' <> '0'
                   ) used where account_id is not null group by 1, 2
               ), need as (
                   select a.family_id, a.fields->'currency'->>'v' as currency, u.date
                   from by_account u
                   join live a on a.family_id = u.family_id and a.entity_type = 'ACCOUNT' and a.record_id = u.account_id
                   union all
                   select family_id, fields->'currency'->>'v', (fields->'month'->>'v') || '-01' from live
                   where entity_type = 'BUDGET_ALLOCATION'
               )
               select n.currency, coalesce(m.fields->'value'->>'v', 'AMD') as main, min(n.date) as earliest
               from need n
               left join live m on m.family_id = n.family_id and m.entity_type = 'SETTING' and m.record_id = 'main_currency'
               where n.currency <> coalesce(m.fields->'value'->>'v', 'AMD')
               group by 1, 2""",
            toIso(RatesCalendar.OFFICIAL_HISTORY_START), toIso(RatesCalendar.OFFICIAL_HISTORY_START),
        ) { Triple(it.getString(1), it.getString(2), LocalDate.parse(it.getString(3))) }
            .filter { (currency, main, _) -> currency in quoted || main in quoted }
        if (rows.isEmpty()) return null
        val currencies = rows.flatMap { listOf(it.first, it.second) }.toSet() - "AMD"
        return HistoryNeed(currencies, rows.minOf { it.third })
    }

    /** Заменяет снимок банка за день: изменённые строки получают новую ревизию, одинаковые остаются. */
    fun replaceBankSnapshot(c: Connection, date: String, bank: String, rows: List<BankRateRow>, fetchedAt: Long): Boolean {
        var changed = false
        for (row in rows) {
            val written = c.update(
                """insert into bank_rate (date, bank, type, currency, buy, sell, fetched_at, revision)
                   values (?::date, ?, ?, ?, ?, ?, ?, nextval('rates_revision_seq'))
                   on conflict (date, bank, type, currency) do update
                   set buy = excluded.buy, sell = excluded.sell, fetched_at = excluded.fetched_at, revision = excluded.revision
                   where bank_rate.buy is distinct from excluded.buy or bank_rate.sell is distinct from excluded.sell""",
                date, bank, row.type, row.currency, row.buy, row.sell, ts(fetchedAt),
            )
            if (written > 0) changed = true
        }
        val keep = rows.map { it.type + "|" + it.currency }.toTypedArray()
        val removed = c.update(
            "delete from bank_rate where date = ?::date and bank = ? and not ((type || '|' || currency) = any (?))",
            date, bank, c.createArrayOf("text", keep),
        )
        return changed || removed > 0
    }

    /** Валюты (кроме AMD) живых счетов всех семей. */
    fun accountCurrencies(c: Connection): Set<String> = c.query(
        """select distinct fields -> 'currency' ->> 'v' from sync_record
           where entity_type = 'ACCOUNT' and fields -> 'deletedAt' ->> 'v' is null and fields -> 'currency' ->> 'v' is not null""",
    ) { it.getString(1) }.filter { it != "AMD" }.toSet()

    suspend fun page(after: Long, limit: Int): RatesResponse = db.inTx { c ->
        // Один снимок для обеих таблиц: ревизия не потеряется между двумя SELECT.
        c.transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
        val official = c.query(
            "select date::text, currency, rate, source, fetched_at, revision from official_rate where revision > ? order by revision limit ?",
            after, limit + 1,
        ) {
            it.getLong(6) to OfficialRateDto(
                it.getString(1), it.getString(2), it.getLong(3), OfficialRateSource.valueOf(it.getString(4)), it.getTimestamp(5).time,
            )
        }
        val bank = c.query(
            "select date::text, bank, type, currency, buy, sell, fetched_at, revision from bank_rate where revision > ? order by revision limit ?",
            after, limit + 1,
        ) {
            it.getLong(8) to BankRateDto(
                it.getString(1), it.getString(2), it.getString(3), it.getString(4),
                it.getLong(5).takeUnless { _ -> it.wasNull() }, it.getLong(6).takeUnless { _ -> it.wasNull() }, it.getTimestamp(7).time,
            )
        }
        val merged = (official.map { Triple(it.first, it.second, null as BankRateDto?) } + bank.map { Triple(it.first, null as OfficialRateDto?, it.second) })
            .sortedBy { it.first }
        val page = merged.take(limit)
        RatesResponse(
            official = page.mapNotNull { it.second },
            bank = page.mapNotNull { it.third },
            after = page.lastOrNull()?.first ?: after,
            hasMore = merged.size > limit,
        )
    }

    companion object {
        fun toIso(date: kotlinx.datetime.LocalDate): String = date.toString()
    }
}
