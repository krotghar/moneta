package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.internal.WriteScope
import app.moneytracker.core.database.internal.toDbDate
import app.moneytracker.core.database.internal.toUuid
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.IdGenerator
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.repository.ExchangeRateRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import app.moneytracker.core.database.Exchange_rate as ExchangeRateRow

internal class SqlExchangeRateRepository(
    private val database: MoneyTrackerDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : ExchangeRateRepository {
    private val queries get() = database.exchangeRateQueries

    override fun observeRates(
        base: CurrencyCode,
        quote: CurrencyCode,
        from: LocalDate,
        to: LocalDate,
    ): Flow<List<ExchangeRate>> =
        queries.selectRange(base.value, quote.value, from.toDbDate(), to.toDbDate()).asFlow().mapToList(dispatcher)
            .map { rows -> rows.map { it.toDomain() } }

    override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> =
        queries.selectOnOrBefore(base.value, quote.value, date.toDbDate()).asFlow().mapToOneOrNull(dispatcher)
            .map { it?.toDomain() }

    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId = writer.write { upsertRow(input) }

    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> {
        if (inputs.isEmpty()) return emptyList()
        return writer.write { inputs.map { upsertRow(it) } }
    }

    private fun WriteScope.upsertRow(input: ExchangeRateInput): ExchangeRateId {
        val existing = queries.selectByKey(input.date.toDbDate(), input.base.value, input.quote.value)
            .executeAsOneOrNull()
        if (existing != null) {
            queries.update(input.rate.scaled, input.source.name, now, existing.id)
            logChange(EntityType.EXCHANGE_RATE, existing.id, ChangeType.UPDATE)
            return ExchangeRateId(existing.id.toUuid())
        }
        val id = idGenerator.newId()
        queries.insert(
            ExchangeRateRow(
                id = id.toString(),
                date = input.date.toDbDate(),
                base_currency = input.base.value,
                quote_currency = input.quote.value,
                rate = input.rate.scaled,
                source = input.source.name,
                created_at = now,
                updated_at = now,
                deleted_at = null,
                author_id = authorId,
            ),
        )
        logChange(EntityType.EXCHANGE_RATE, id.toString(), ChangeType.CREATE)
        return ExchangeRateId(id)
    }

    override suspend fun delete(id: ExchangeRateId) {
        val key = id.value.toString()
        writer.write {
            queries.selectById(key).executeAsOneOrNull() ?: throw DomainException.NotFound("ExchangeRate", key)
            queries.softDelete(now, now, key)
            logChange(EntityType.EXCHANGE_RATE, key, ChangeType.DELETE)
        }
    }
}
