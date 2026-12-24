package app.moneta.core.rates.fake

import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.repository.ExchangeRateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import kotlin.uuid.Uuid

val FAKE_META = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)

/** In-memory stand-in with the same key semantics as `SqlExchangeRateRepository`. */
class FakeExchangeRateRepository(initial: List<ExchangeRate> = emptyList()) : ExchangeRateRepository {
    val rates = MutableStateFlow(initial)
    private var nextId = 1000

    override fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate): Flow<List<ExchangeRate>> =
        rates.map { list -> list.filter { it.base == base && it.quote == quote && it.date in from..to }.sortedBy { it.date } }

    override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> =
        rates.map { list -> list.filter { it.base == base && it.quote == quote && it.date <= date }.maxByOrNull { it.date } }

    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId = upsertAll(listOf(input)).single()

    /** Observers see the batch as one change, as after a database transaction. */
    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> {
        var updated = rates.value
        val ids = inputs.map { input ->
            val existing = updated.firstOrNull { it.date == input.date && it.base == input.base && it.quote == input.quote }
            val id = existing?.id ?: ExchangeRateId(Uuid.fromLongs(0, (nextId++).toLong()))
            val rate = ExchangeRate(id, input.date, input.base, input.quote, input.rate, input.source, FAKE_META)
            updated = updated.filterNot { it.id == id } + rate
            id
        }
        rates.value = updated
        return ids
    }

    override suspend fun delete(id: ExchangeRateId) {
        rates.value = rates.value.filterNot { it.id == id }
    }
}
