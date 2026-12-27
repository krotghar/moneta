package app.moneta.web

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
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
import app.moneta.core.model.repository.SavingsGoalRepository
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

/** The dev build: `?demo` fills the empty in-memory database with synthetic data instead of the family, no sign-in. */
internal suspend fun seedDemo(koin: Koin): Boolean {
    if (!demoAsked()) return false
    seedDemoData(koin, Clock.System.todayIn(TimeZone.currentSystemDefault()))
    return true
}

private fun demoAsked(): Boolean = js("new URLSearchParams(window.location.search).has('demo')")

/**
 * Synthetic data dated from [today]: cards and cash, a deposit with goals, a car loan, categories, eight recurring rules
 * (one of them overdue, one finished), two months of everyday expenses and debts. No real data.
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
    val depositTerms = LoanTerms(FixedDecimal.parse("9"), yearStart, 24, PeriodUnit.MONTH, true, 1, PeriodUnit.MONTH)
    val deposit = accounts.create(AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, amd(1_000_000), yearStart, depositTerms))
    val loanStart = today.minus(DatePeriod(years = 2, months = 2))
    val loanTerms = LoanTerms(FixedDecimal.parse("14"), loanStart, 60, PeriodUnit.MONTH, false, null, null)
    val loan = accounts.create(AccountInput("Автокредит", AccountType.LOAN, AMD, false, false, -amd(1_850_000), yearStart, loanTerms))
    accounts.updatePlanning(loan, null, LoanPlan(amd(3_000_000), LoanPaymentKind.ANNUITY, amd(69_800)))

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

    operations.create(OperationInput(today, OperationDetails.Transfer(card, amd(20_000), cash, amd(20_000), null), null, emptySet()))
    seedDemoGoals(koin, deposit, today)
    seedDemoDebts(koin, card, usdCard, today)
    seedDemoStatementOperations(koin, card, rent, daily, salary, subscriptions, today)
}

private suspend fun seedDemoGoals(koin: Koin, deposit: AccountId, today: LocalDate) {
    val goals = koin.get<SavingsGoalRepository>()
    val vacation = goals.create(deposit, SavingsGoalInput("Отпуск", amd(900_000), today.plus(DatePeriod(months = 6))))
    val repair = goals.create(deposit, SavingsGoalInput("Ремонт на кухне и в прихожей", amd(2_000_000), null))
    goals.move(today, mapOf(vacation to amd(340_000), repair to amd(500_000)))
}

/** Someone who owes, someone the user owes, a debt both ways in two currencies and a settled one. */
private suspend fun seedDemoDebts(koin: Koin, card: AccountId, usdCard: AccountId, today: LocalDate) {
    val payees = koin.get<PayeeRepository>()
    val operations = koin.get<OperationRepository>()
    val aram = payees.create("Арам")
    val narek = payees.create("Нарек")
    val anna = payees.create("Анна Мартиросян-Григорян")
    val gor = payees.create("Гор")

    suspend fun debt(daysAgo: Int, account: AccountId, minor: Long, direction: DebtDirection, person: PayeeId) {
        val details = OperationDetails.Debt(account, minor, direction, person)
        operations.create(OperationInput(today.minus(DatePeriod(days = daysAgo)), details, null, emptySet()))
    }

    debt(70, card, amd(80_000), DebtDirection.GIVEN, aram)
    debt(20, card, amd(30_000), DebtDirection.RECEIVED, aram)
    debt(40, card, amd(45_000), DebtDirection.RECEIVED, narek)
    debt(90, card, amd(125_000), DebtDirection.GIVEN, anna)
    debt(12, usdCard, 30_000, DebtDirection.RECEIVED, anna)
    debt(120, card, amd(20_000), DebtDirection.GIVEN, gor)
    debt(100, card, amd(20_000), DebtDirection.RECEIVED, gor)
}

/**
 * Operations on «Карта Ameria» that meet rows of the synthetic statement file of the reconcile preview, which is always
 * of November 2026: two months of everyday expenses do not repeat its amounts. Skipped before December 2026.
 */
private suspend fun seedDemoStatementOperations(
    koin: Koin,
    card: AccountId,
    rent: CategoryId,
    daily: CategoryId,
    salary: CategoryId,
    subscriptions: CategoryId,
    today: LocalDate,
) {
    if (today < LocalDate(2026, 12, 1)) return
    val operations = koin.get<OperationRepository>()

    suspend fun add(day: Int, details: OperationDetails) {
        operations.create(OperationInput(LocalDate(2026, 11, day), details, null, emptySet()))
    }

    add(5, OperationDetails.Expense(card, amd(3_100), subscriptions, null, Money(799, USD), ConversionSource.BANK_CARD))
    add(10, OperationDetails.Expense(card, amd(250_000), rent, null))
    add(15, OperationDetails.Income(card, amd(650_000), salary, null))
    // Similar by amount to the taxi row: 9 400 in the file.
    add(21, OperationDetails.Expense(card, amd(9_000), daily, null))
    add(26, OperationDetails.Expense(card, amd(6_300), daily, null))
    add(27, OperationDetails.Expense(card, amd(6_200), daily, null))
}
