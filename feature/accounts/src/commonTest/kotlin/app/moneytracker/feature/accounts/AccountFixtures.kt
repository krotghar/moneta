package app.moneytracker.feature.accounts

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.account.LoanTerms
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal val AMD = CurrencyCode("AMD")
internal val USD = CurrencyCode("USD")
internal val EUR = CurrencyCode("EUR")

internal val today = LocalDate(2026, 11, 30)

private val meta = RecordMeta(
    createdAt = Instant.fromEpochSeconds(0),
    updatedAt = Instant.fromEpochSeconds(0),
    deletedAt = null,
    authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")),
)

internal val depositTerms = LoanTerms(
    interestRatePercent = FixedDecimal.parse("9"),
    startDate = LocalDate(2026, 12, 1),
    periodCount = 12,
    periodUnit = PeriodUnit.MONTH,
    capitalization = false,
    payoffStep = null,
    payoffUnit = null,
)

internal val cashAmd = Account(
    id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001")),
    name = "Наличные",
    type = AccountType.CASH,
    currency = AMD,
    inBudget = true,
    archived = false,
    startBalance = Money(0, AMD),
    startDate = LocalDate(2026, 1, 1),
    loanTerms = null,
    externalRef = null,
    meta = meta,
)

internal val cardUsd = cashAmd.copy(
    id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000002")),
    name = "Карта USD",
    type = AccountType.CARD,
    currency = USD,
    startBalance = Money(0, USD),
)

internal val depositAmdOffBudget = cashAmd.copy(
    id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000003")),
    name = "Накопительный",
    type = AccountType.DEPOSIT,
    inBudget = false,
    loanTerms = depositTerms,
)

internal val savingsAmdOffBudget = cashAmd.copy(
    id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000004")),
    name = "Копилка",
    inBudget = false,
)

internal val archivedCashAmd = cashAmd.copy(
    id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000005")),
    name = "Старый кошелёк",
    archived = true,
)
