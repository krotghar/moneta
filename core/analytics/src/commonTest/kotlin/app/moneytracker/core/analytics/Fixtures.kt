package app.moneytracker.core.analytics

import app.moneytracker.core.budget.RateTable
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal val AMD = CurrencyCode("AMD")
internal val USD = CurrencyCode("USD")
internal val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)

internal val today = LocalDate(2026, 11, 18)
internal val accountsStart = LocalDate(2026, 1, 1)

internal val card = AccountId(Uuid.fromLongs(0, 11))
internal val cash = AccountId(Uuid.fromLongs(0, 12))
internal val usdCard = AccountId(Uuid.fromLongs(0, 13))
internal val deposit = AccountId(Uuid.fromLongs(0, 14))
internal val usdSavings = AccountId(Uuid.fromLongs(0, 15))
internal val loan = AccountId(Uuid.fromLongs(0, 16))

internal val cardAccount = Account(card, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), accountsStart, null, null, meta)
internal val cashAccount = Account(cash, "Cash", AccountType.CASH, AMD, true, false, Money(0, AMD), accountsStart, null, null, meta)
internal val usdCardAccount = Account(usdCard, "USD card", AccountType.CARD, USD, true, false, Money(0, USD), accountsStart, null, null, meta)
internal val depositAccount = Account(deposit, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), accountsStart, null, null, meta)
internal val usdSavingsAccount = Account(usdSavings, "USD savings", AccountType.BANK_ACCOUNT, USD, false, false, Money(0, USD), accountsStart, null, null, meta)
internal val loanAccount = Account(loan, "Loan", AccountType.LOAN, AMD, false, false, Money(0, AMD), accountsStart, null, null, meta, countInSavings = false)

internal val food = CategoryId(Uuid.fromLongs(0, 31))
internal val cafe = CategoryId(Uuid.fromLongs(0, 32))
internal val taxi = CategoryId(Uuid.fromLongs(0, 33))
internal val salary = CategoryId(Uuid.fromLongs(0, 34))
internal val bonus = CategoryId(Uuid.fromLongs(0, 35))

internal val categoryList = listOf(
    Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(cafe, food, "Cafe", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(taxi, null, "Taxi", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(salary, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, meta),
    Category(bonus, null, "Bonus", CategoryKind.BOTH, false, false, null, null, null, meta),
)

internal val usdRateNovember1 = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(0, 301)), LocalDate(2026, 11, 1), USD, AMD, FixedDecimal.parse("400"), RateSource.CBA, meta,
)
internal val usdRateNovember10 = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(0, 302)), LocalDate(2026, 11, 10), USD, AMD, FixedDecimal.parse("410"), RateSource.CBA, meta,
)

internal val baseInput = AnalyticsInput(
    mainCurrency = AMD,
    budgetStartMonth = YearMonth(2026, 9),
    accounts = listOf(cardAccount, cashAccount, usdCardAccount, depositAccount, usdSavingsAccount, loanAccount),
    categories = categoryList,
    operations = emptyList(),
    allocations = emptyList(),
    recurringOperations = emptyList(),
    hiddenPatterns = emptySet(),
    rates = RateTable(listOf(usdRateNovember1, usdRateNovember10), AMD),
    today = today,
)

/** An expense of 1 000 minor units on the card; tests copy it with their own id, date and details. */
internal val operationTemplate = Operation(
    OperationId(Uuid.fromLongs(0, 1)),
    LocalDate(2026, 1, 1),
    OperationDetails.Expense(card, 1_000, null, null),
    null, emptySet(), null, null, null, meta,
)
