package app.moneta.sync.client

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.BankRate
import app.moneta.core.model.rate.BankRateType
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.ServerRates
import app.moneta.core.rates.ServerRatesWriter
import app.moneta.sync.client.engine.ServerRatesSink
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.protocol.api.OfficialRateSource
import app.moneta.sync.protocol.api.RatesResponse
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** S7: `/v1/rates` into the local rate tables; rows of banks or types this app version does not know are skipped. */
internal class ServerRatesAdapter(private val engine: SyncEngine, private val writer: ServerRatesWriter) : ServerRates {

    override suspend fun pull(): Boolean = engine.syncRates(
        ServerRatesSink { response -> write(response) },
    )

    private suspend fun write(response: RatesResponse) {
        writer.writeOfficial(
            response.official.filter { it.source != OfficialRateSource.UNKNOWN }.map {
                ServerOfficialRate(LocalDate.parse(it.date), CurrencyCode(it.currency), FixedDecimal(it.rate), it.source == OfficialRateSource.MARKET)
            },
        )
        writer.writeBank(
            response.bank.mapNotNull { dto ->
                val bank = Bank.entries.firstOrNull { it.name == dto.bank } ?: return@mapNotNull null
                val type = BankRateType.entries.firstOrNull { it.name == dto.type } ?: return@mapNotNull null
                if (dto.buy == null && dto.sell == null) return@mapNotNull null
                BankRate(
                    LocalDate.parse(dto.date), bank, type, CurrencyCode(dto.currency), dto.buy?.let(::FixedDecimal),
                    dto.sell?.let(::FixedDecimal), Instant.fromEpochMilliseconds(dto.fetchedAt),
                )
            },
        )
    }
}
