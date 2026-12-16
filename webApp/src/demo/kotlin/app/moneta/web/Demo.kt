package app.moneta.web

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.koin.core.Koin
import kotlin.time.Clock

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

/** AMD whole drams → minor units. */
private fun amd(drams: Long): Long = drams * 100

/** The next date with day-of-month [day] that is not before [today]. */
private fun nextMonthly(day: Int, today: LocalDate): LocalDate {
    val thisMonth = LocalDate(today.year, today.month, day)
    return if (thisMonth >= today) thisMonth else thisMonth.plus(1, DateTimeUnit.MONTH)
}

/** The latest date with day-of-month [day] before [today]. */
private fun previousMonthly(day: Int, today: LocalDate): LocalDate {
    val thisMonth = LocalDate(today.year, today.month, day)
    return if (thisMonth < today) thisMonth else thisMonth.minus(1, DateTimeUnit.MONTH)
}

/** The dev build: `?demo` fills the empty in-memory database with synthetic data. */
/** `?demo`: synthetic data instead of the family, no sign-in. */
internal suspend fun seedDemo(koin: Koin): Boolean {
    if (!demoAsked()) return false
    seedDemoData(koin, Clock.System.todayIn(TimeZone.currentSystemDefault()))
    return true
}

private fun demoAsked(): Boolean = js("new URLSearchParams(window.location.search).has('demo')")

/**
 * Synthetic data dated from [today]: four accounts, categories, eight recurring rules (one of them overdue, one
 * finished) and two months of everyday expenses. No real data.
 */
private suspend fun seedDemoData(koin: Koin, today: LocalDate) {
    val settings = koin.get<SettingsRepository>()
    val accounts = koin.get<AccountRepository>()
    val categories = koin.get<CategoryRepository>()
    val payees = koin.get<PayeeRepository>()
    val operations = koin.get<OperationRepository>()
    val rules = koin.get<RecurringOperationRepository>()
    val rates = koin.get<ExchangeRateRepository>()

    settings.setMainCurrency(AMD)
    settings.setBudgetStartMonth(YearMonth(today.year, 1))
    rates.upsert(ExchangeRateInput(today.minus(DatePeriod(days = 30)), USD, AMD, FixedDecimal.parse("390"), RateSource.CBA))

    val yearStart = LocalDate(today.year, 1, 1)
    val card = accounts.create(AccountInput("Карта Ameria", AccountType.CARD, AMD, true, false, amd(900_000), yearStart, null))
    val cash = accounts.create(AccountInput("Наличные", AccountType.CASH, AMD, true, false, amd(40_000), yearStart, null))
    val usdCard = accounts.create(AccountInput("Карта USD", AccountType.CARD, USD, true, false, 50_000, yearStart, null))
    val deposit = accounts.create(AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, amd(1_000_000), yearStart, null))

    suspend fun category(name: String, parent: CategoryId?, icon: String, color: Int, kind: CategoryKind = CategoryKind.EXPENSE) =
        categories.create(CategoryInput(parent, name, kind, false, color, icon))

    val home = category("Жильё", null, "home", 7)
    val rent = category("Аренда", home, "key", 7)
    val utilities = category("Коммунальные", home, "bolt", 7)
    val internet = category("Интернет", home, "wifi", 2)
    val subscriptions = category("Подписки", null, "subscriptions", 4)
    val music = category("Музыка", subscriptions, "music_note", 4)
    val health = category("Здоровье", null, "medication", 3)
    val pool = category("Бассейн", health, "pool", 3)
    val daily = category("Продукты", null, "shopping_cart", 0)
    val salary = category("Зарплата", null, "payments", 0, CategoryKind.INCOME)

    val landlord = payees.create("Арендодатель")
    val market = payees.create("Супермаркет «Север»")

    suspend fun rule(
        details: OperationDetails,
        rule: RecurrenceRule,
        comment: String? = null,
        trackFrom: LocalDate? = null,
    ) = rules.create(RecurringOperationInput(details, comment, rule, trackFrom))

    rule(OperationDetails.Expense(card, amd(8_000), internet, null), RecurrenceRule(nextMonthly(1, today), null, PeriodUnit.MONTH, 1))
    rule(
        OperationDetails.Expense(card, amd(12_000), utilities, null),
        RecurrenceRule(previousMonthly(28, today), null, PeriodUnit.MONTH, 1),
    )
    rule(
        OperationDetails.Expense(cash, amd(5_000), pool, null),
        RecurrenceRule(today, null, PeriodUnit.WEEK, 1, weekdays = setOf(DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY)),
    )
    rule(OperationDetails.Expense(usdCard, 399, music, null), RecurrenceRule(nextMonthly(5, today), null, PeriodUnit.MONTH, 1))
    rule(
        OperationDetails.Expense(card, amd(250_000), rent, landlord),
        RecurrenceRule(nextMonthly(10, today), null, PeriodUnit.MONTH, 1),
    )
    rule(OperationDetails.Income(card, amd(650_000), salary, null), RecurrenceRule(nextMonthly(15, today), null, PeriodUnit.MONTH, 1))
    rule(OperationDetails.Transfer(card, amd(50_000), deposit, amd(50_000), null), RecurrenceRule(nextMonthly(16, today), null, PeriodUnit.MONTH, 1))
    // Finished: twelve payments, the last on the 20th of the month before last; `trackFrom` buries the older ones.
    val lastPayment = previousMonthly(20, today).minus(1, DateTimeUnit.MONTH)
    rule(
        OperationDetails.Expense(card, amd(15_000), null, null),
        RecurrenceRule(lastPayment.minus(11, DateTimeUnit.MONTH), null, PeriodUnit.MONTH, 1, count = 12),
        comment = "Телефон в рассрочку",
        trackFrom = lastPayment.plus(DatePeriod(days = 1)),
    )

    suspend fun expense(date: LocalDate, account: AccountId, minor: Long, category: CategoryId?, payee: PayeeId? = null) {
        operations.create(OperationInput(date, OperationDetails.Expense(account, minor, category, payee), null, emptySet()))
    }
    expense(today.minus(DatePeriod(days = 1)), card, amd(41_300), daily, market)
    expense(today, cash, amd(2_400), daily)
    expense(today.minus(DatePeriod(days = 1)), cash, amd(1_500), null)
    // A planned one-off operation after today (P13).
    expense(today.plus(DatePeriod(days = 3)), card, amd(9_000), daily)
    for (day in 2..60) {
        expense(today.minus(DatePeriod(days = day)), if (day % 3 == 0) cash else card, amd(3_000L + (day * 1_700L) % 20_000), daily, market)
    }
}
