package app.moneta.feature.debts.preview

import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.datetime.LocalDate
import org.koin.core.Koin

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

internal val PREVIEW_TODAY = LocalDate(2026, 12, 1)

internal class PreviewIds(
    val owesMe: PayeeId,
    val iOwe: PayeeId,
    val twoCurrencies: PayeeId,
    val settled: PayeeId,
)

private fun minor(amount: Long): Long = amount * 100

/** Synthetic people and debts. No real data. */
internal suspend fun seedPreviewData(koin: Koin, today: LocalDate): PreviewIds {
    val accounts = koin.get<AccountRepository>()
    val payees = koin.get<PayeeRepository>()
    val operations = koin.get<OperationRepository>()

    koin.get<SettingsRepository>().setMainCurrency(AMD)
    koin.get<ExchangeRateRepository>().upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("387.5"), RateSource.CBA))

    val start = LocalDate(2026, 1, 1)
    val card = accounts.create(AccountInput("Карта Ameria", AccountType.CARD, AMD, true, false, minor(412_850), start, null))
    val usdCard = accounts.create(AccountInput("Карта USD", AccountType.CARD, USD, true, false, minor(1_240), start, null))

    val owesMe = payees.create("Арам")
    val iOwe = payees.create("Нарек")
    val twoCurrencies = payees.create("Анна Мартиросян-Григорян")
    val settled = payees.create("Гор")

    suspend fun debt(date: LocalDate, account: app.moneta.core.model.account.AccountId, amount: Long, direction: DebtDirection, person: PayeeId, comment: String? = null) {
        operations.create(OperationInput(date, OperationDetails.Debt(account, minor(amount), direction, person), comment, emptySet()))
    }

    debt(LocalDate(2026, 10, 12), card, 80_000, DebtDirection.GIVEN, owesMe, "на ремонт")
    debt(LocalDate(2026, 11, 5), card, 30_000, DebtDirection.RECEIVED, owesMe)
    debt(LocalDate(2026, 11, 3), card, 45_000, DebtDirection.RECEIVED, iOwe, "на билеты")
    debt(LocalDate(2026, 9, 20), card, 1_250_000, DebtDirection.GIVEN, twoCurrencies)
    debt(LocalDate(2026, 11, 25), usdCard, 300, DebtDirection.RECEIVED, twoCurrencies)
    debt(LocalDate(2026, 8, 1), card, 20_000, DebtDirection.GIVEN, settled)
    debt(LocalDate(2026, 8, 28), card, 20_000, DebtDirection.RECEIVED, settled)
    return PreviewIds(owesMe, iOwe, twoCurrencies, settled)
}
