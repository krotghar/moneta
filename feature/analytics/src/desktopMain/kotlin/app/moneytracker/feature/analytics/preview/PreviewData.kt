package app.moneytracker.feature.analytics.preview

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.NewOperation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.recurring.RecurringOperationInput
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import kotlin.random.Random

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

/** «Today» of the preview, as on the canvas: November 2026 is the current month, 18 days have passed. */
internal val PREVIEW_TODAY = LocalDate(2026, 11, 18)

/** How much history the synthetic household has. */
internal enum class PreviewHistory(val argument: String) {
    /** From June 2023: three and a half years, trends, a year ago, the year calendar. */
    Full("full"),

    /** From September 2026: two full months, the «мало истории» states. */
    Short("short"),

    /** A main currency and accounts, but no operations. */
    Empty("empty"),
}

private fun amd(drams: Long): Long = drams * 100

/** Ids the snapshot opens screens with. */
internal class PreviewIds(val cafe: CategoryId, val groceries: CategoryId, val restaurants: CategoryId)

/**
 * A made-up household paid in drams on a budget card: rent that went up in November 2026, groceries slowly falling,
 * cafés and taxis growing for half a year, subscriptions in dollars (one got more expensive), savings sent to a deposit
 * every month, a dollar deposit, a term deposit outside the reserve, a loan. Deterministic. No real data.
 */
internal suspend fun seedPreviewData(koin: Koin, history: PreviewHistory): PreviewIds {
    val settings = koin.get<SettingsRepository>()
    val accounts = koin.get<AccountRepository>()
    val categories = koin.get<CategoryRepository>()
    val payees = koin.get<PayeeRepository>()
    val tags = koin.get<TagRepository>()
    val operations = koin.get<OperationRepository>()
    val budget = koin.get<BudgetRepository>()
    val rates = koin.get<ExchangeRateRepository>()
    val recurring = koin.get<RecurringOperationRepository>()

    val start = when (history) {
        PreviewHistory.Full -> LocalDate(2023, 6, 1)
        PreviewHistory.Short, PreviewHistory.Empty -> LocalDate(2026, 9, 1)
    }
    settings.setMainCurrency(AMD)
    settings.setBudgetStartMonth(start.yearMonth)

    val rateInputs = generateSequence(start.minus(DatePeriod(days = 7))) { it.plus(DatePeriod(days = 1)) }
        .takeWhile { it <= PREVIEW_TODAY }
        .map { day ->
            val drift = (day.toEpochDays() % 40).toInt() - 20
            ExchangeRateInput(day, USD, AMD, FixedDecimal.parse("${388 + drift / 4}.${(drift + 20) % 10}0"), RateSource.CBA)
        }.toList()
    rates.upsertAll(rateInputs)

    val card = accounts.create(AccountInput("Карта Ameria", AccountType.CARD, AMD, true, false, amd(180_000), start, null))
    val cash = accounts.create(AccountInput("Наличные", AccountType.CASH, AMD, true, false, amd(30_000), start, null))
    val usdCard = accounts.create(AccountInput("Карта USD", AccountType.CARD, USD, true, false, 12_000, start, null))
    val savings = accounts.create(AccountInput("Накопительный", AccountType.DEPOSIT, AMD, false, false, amd(150_000), start, null))
    val usdDeposit = accounts.create(AccountInput("Валютный вклад", AccountType.DEPOSIT, USD, false, false, 50_000, start, null))
    val termDeposit = accounts.create(AccountInput("Срочный вклад", AccountType.DEPOSIT, AMD, false, false, amd(500_000), start, null))
    accounts.updateCountInSavings(termDeposit, false)
    val loan = accounts.create(AccountInput("Кредит на ноутбук", AccountType.LOAN, AMD, false, false, -amd(240_000), LocalDate(2026, 3, 1), null))

    suspend fun category(name: String, parent: CategoryId?, icon: String?, color: Int?, kind: CategoryKind = CategoryKind.EXPENSE) =
        categories.create(CategoryInput(parent, name, kind, false, color, icon))

    val home = category("Жильё", null, "home", 7)
    val rent = category("Аренда", home, "key", null)
    val utilities = category("Коммунальные", home, "bolt", null)
    val groceries = category("Продукты", null, "shopping_cart", 0)
    val cafe = category("Кафе", null, "restaurant", 2)
    val restaurants = category("Рестораны", cafe, null, null)
    val coffee = category("Кофейни", cafe, "local_cafe", null)
    val delivery = category("Доставка", cafe, "delivery_dining", null)
    val transport = category("Транспорт", null, "local_taxi", 1)
    val subscriptions = category("Подписки", null, "subscriptions", 4)
    val health = category("Здоровье", null, "medication", 3)
    val sport = category("Спорт", null, "pool", 5)
    val clothes = category("Одежда", null, "checkroom", 6)
    val gifts = category("Подарки", null, "redeem", 4)
    val other = category("Другое", null, "more_horiz", 6)
    val salary = category("Зарплата", null, "payments", 0, CategoryKind.INCOME)
    val cashback = category("Кэшбэк", null, "savings", 1, CategoryKind.INCOME)

    val tashir = payees.create("Ресторан «Ташир»")
    val lavash = payees.create("Лаваш")
    val abovyan = payees.create("Кофейня на Абовяна")
    val eats = payees.create("Yandex Eats")
    val city = payees.create("Ереван Сити")
    val go = payees.create("Yandex Go")
    val guests = tags.create(TagInput("гости", false))

    val rentRule = recurring.create(
        RecurringOperationInput(
            OperationDetails.Expense(card, amd(250_000), rent, null),
            "Аренда квартиры",
            RecurrenceRule(LocalDate(2026, 11, 10), null, PeriodUnit.MONTH, 1),
        ),
    )

    if (history == PreviewHistory.Empty) return PreviewIds(cafe, groceries, restaurants)

    val random = Random(42)
    val items = ArrayList<NewOperation>()
    fun add(date: LocalDate, details: OperationDetails, comment: String? = null, tagIds: Set<TagId> = emptySet(), rule: RecurringOperationId? = null) {
        if (date < start) return
        items += NewOperation(input = OperationInput(date, details, comment, tagIds), externalRef = null, originalPayee = null, recurringOperationId = rule)
    }
    fun expense(date: LocalDate, account: AccountId, minor: Long, category: CategoryId?, payee: PayeeId? = null, comment: String? = null, tagIds: Set<TagId> = emptySet()) =
        add(date, OperationDetails.Expense(account, minor, category, payee), comment, tagIds)

    var month = start.yearMonth
    val last = PREVIEW_TODAY.yearMonth
    val allocations = ArrayList<AllocationChange>()
    while (month <= last) {
        val index = monthsBetween(YearMonth(2026, 5), month)
        val days = month.lastDay.day
        fun day(d: Int) = LocalDate(month.year, month.month, minOf(d, days))
        val growth = if (index > 0) index else 0

        add(day(25), OperationDetails.Income(card, amd(if (month >= YearMonth(2025, 9)) 650_000 else 560_000), salary, null))
        if (month.month.ordinal % 3 == 0) add(day(4), OperationDetails.Income(card, amd(2_000L + random.nextLong(3_000)), cashback, null))

        val rentAmount = when {
            month >= YearMonth(2026, 11) -> 250_000L
            month >= YearMonth(2025, 1) -> 240_000L
            else -> 220_000L
        }
        add(day(10), OperationDetails.Expense(card, amd(rentAmount), rent, null), "Аренда квартиры", rule = if (month >= YearMonth(2026, 11)) rentRule else null)
        expense(day(3), card, amd(10_000L + random.nextLong(4_000)), utilities, comment = "Коммунальные")

        val groceryTrips = 8
        val groceryMonthly = 66_000L - growth.coerceAtMost(6) * 1_800L
        repeat(groceryTrips) {
            val tag = if (random.nextInt(9) == 0) setOf(guests) else emptySet()
            val share = groceryMonthly / groceryTrips
            expense(day(1 + random.nextInt(days)), card, amd(share / 3 + random.nextLong(share * 4 / 3)), groceries, city, tagIds = tag)
        }

        val cafeMonthly = 17_000L + growth.coerceAtMost(6) * 3_000L
        val cafeVisits = 6 + growth.coerceAtMost(6) / 2
        repeat(cafeVisits) { visit ->
            val (sub, payee) = when (visit % 3) {
                0 -> restaurants to (if (visit % 2 == 0) tashir else lavash)
                1 -> coffee to abovyan
                else -> delivery to eats
            }
            val tag = if (sub == restaurants && random.nextInt(4) == 0) setOf(guests) else emptySet()
            val share = cafeMonthly / cafeVisits
            expense(day(1 + random.nextInt(days)), if (visit % 4 == 3) cash else card, amd(share / 2 + random.nextLong(share)), sub, payee, tagIds = tag)
        }

        val taxiMonthly = 9_000L + growth.coerceAtMost(6) * 1_250L
        repeat(5) { expense(day(1 + random.nextInt(days)), cash, amd(taxiMonthly / 10 + random.nextLong(taxiMonthly / 5)), transport, go) }

        val music = if (month >= YearMonth(2026, 6)) 399L else 349L
        expense(day(12), usdCard, music, subscriptions, comment = "Музыка")
        expense(day(5), usdCard, 2_000L, subscriptions, comment = "Claude")
        expense(day(20), card, amd(4_900), subscriptions, comment = "Кино")
        expense(day(1), card, amd(15_000), sport, comment = "Бассейн")

        if (random.nextInt(3) == 0) expense(day(14 + random.nextInt(10)), card, amd(3_000L + random.nextLong(8_000)), health)
        if (random.nextInt(4) == 0) expense(day(7 + random.nextInt(15)), card, amd(8_000L + random.nextLong(20_000)), clothes)
        if (random.nextInt(5) == 0) expense(day(9 + random.nextInt(15)), card, amd(2_000L + random.nextLong(6_000)), gifts)
        expense(day(16), cash, amd(500L + random.nextLong(1_500)), other)
        if (month.month.ordinal == 11) expense(day(28), card, amd(85_000), gifts, comment = "Новый год")

        add(day(26), OperationDetails.Transfer(card, amd(100_000), savings, amd(100_000), null))
        add(day(15), OperationDetails.Transfer(card, amd(20_000), cash, amd(20_000), null))
        if (month == YearMonth(2026, 7)) add(day(20), OperationDetails.Transfer(savings, amd(150_000), card, amd(150_000), null))
        if (month.month.ordinal % 4 == 1) add(day(27), OperationDetails.Transfer(card, amd(390_000), usdDeposit, 100_000, null))
        if (month >= YearMonth(2026, 3)) add(day(8), OperationDetails.Transfer(card, amd(20_000), loan, amd(20_000), null))
        if (month == YearMonth(2026, 10)) add(day(11), OperationDetails.Income(card, amd(2_400), delivery, null), "Возврат за доставку")

        listOf(
            rent to rentAmount, utilities to 14_000L, groceries to 60_000L, restaurants to 12_000L, coffee to 10_000L, delivery to 8_000L, transport to 15_000L,
            subscriptions to 10_000L, health to 6_000L, sport to 15_000L, clothes to 8_000L, gifts to 5_000L,
        ).forEach { (category, drams) -> allocations += AllocationChange(category, month, Money(amd(drams), AMD)) }
        month = month.plusOne()
    }
    // Planned after «today»: none of it may reach the reports.
    expense(PREVIEW_TODAY.plus(DatePeriod(days = 3)), card, amd(9_999), cafe, tashir)

    operations.createAll(items.filter { it.input.date <= PREVIEW_TODAY.plus(DatePeriod(days = 3)) })
    budget.setAllocations(allocations)
    return PreviewIds(cafe, groceries, restaurants)
}

private fun YearMonth.plusOne(): YearMonth = if (month.ordinal == 11) YearMonth(year + 1, 1) else YearMonth(year, month.ordinal + 2)

private fun monthsBetween(from: YearMonth, to: YearMonth): Int = (to.year * 12 + to.month.ordinal) - (from.year * 12 + from.month.ordinal)

