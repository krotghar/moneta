package app.moneta.feature.budget.preview

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.BudgetTreeNotice
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.core.Koin

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

internal val PREVIEW_START = YearMonth(2026, 10)
internal val PREVIEW_MONTH = YearMonth(2026, 11)
internal val PREVIEW_NEXT_MONTH = YearMonth(2026, 12)

/** The preview's «today»: the last synthetic operation is dated this day, so November is the current month whatever the real date is. */
internal val PREVIEW_TODAY = LocalDate(2026, 11, 29)

/** Synthetic cases of the expected incomes under «Свободные». */
internal enum class PreviewScenario(val argument: String) {
    /** Free money is positive; two expected inflows, no verdict. */
    Plain("plain"),

    /** Free money is −11 190 ֏; the expected incomes are bigger than the minus, the budget still says nothing about covering it. */
    Covers("covers"),

    /** Free money is −11 190 ֏; a small income is expected. */
    Short("short"),

    /** Free money is −11 190 ֏; nothing is expected. */
    None("none"),

    /** Free money is positive; «Кафе» and «Транспорт» are in minus: the «Перерасход» row lists both. */
    Overspent("overspent"),

    /** The data of [Plain] without expected operations, but with recurring rules: the expected ones of December. */
    Recurring("recurring"),

    /** The group «Коммуналка»: «Интернет» overspent by 1 500 ֏ and covered by the parent's own money. */
    Tree("tree"),

    /** The group «Коммуналка»: «Интернет» overspent by 6 000 ֏, the own envelope covers 5 000 ֏ and 1 000 ֏ remain. */
    TreeShort("tree-short"),

    /** The data of [Tree] with the one-time notice about the recalculated history still unseen. */
    TreeNotice("tree-notice"),

    /** The group «Коммуналка»: the parent's own money is 1 500 ֏ below zero (direct spending), the group stays at +2 000 ֏. */
    TreeOwnMinus("tree-own-minus"),

    /** The data of [Plain] with the budget running since August: three past months with figures. */
    History("history"),
    ;

    val isTree: Boolean get() = this == Tree || this == TreeShort || this == TreeNotice || this == TreeOwnMinus
}

/** The categories the screens of the snapshot open. */
internal class PreviewCategories(
    val cafe: CategoryId,
    val subscriptions: CategoryId,
    val archivedWithRemainder: CategoryId? = null,
    /** The group «Коммуналка» (the parent's own money has the same id) and its subcategory «Интернет». */
    val treeGroup: CategoryId? = null,
    val treeInternet: CategoryId? = null,
)

private const val OVER_DRAMS = 11_190L

/** What «Отпуск» gets in November before the scenarios take more from the free money. */
private val VACATION_ALLOCATED = amd(50_000)

/** AMD whole drams → minor units. */
private fun amd(drams: Long): Long = drams * 100

/**
 * Synthetic budget for the preview: two months of a made-up household, an overspent «Кафе», a refund,
 * a USD card, a transfer from savings and allocations set aside for December. No real data.
 */
internal suspend fun seedPreviewData(koin: Koin, scenario: PreviewScenario = PreviewScenario.Plain): PreviewCategories {
    val settings = koin.get<SettingsRepository>()
    val accounts = koin.get<AccountRepository>()
    val categories = koin.get<CategoryRepository>()
    val payees = koin.get<PayeeRepository>()
    val operations = koin.get<OperationRepository>()
    val budget = koin.get<BudgetRepository>()
    val rates = koin.get<ExchangeRateRepository>()
    val recurring = koin.get<RecurringOperationRepository>()

    settings.setMainCurrency(AMD)
    settings.setBudgetStartMonth(PREVIEW_START)
    rates.upsert(ExchangeRateInput(LocalDate(2026, 10, 1), USD, AMD, FixedDecimal.parse("390"), RateSource.CBA))

    val yearStart = LocalDate(2026, 1, 1)
    val card = accounts.create(AccountInput("Карта Ameria", AccountType.CARD, AMD, true, false, amd(520_000), yearStart, null))
    val cash = accounts.create(AccountInput("Наличные", AccountType.CASH, AMD, true, false, amd(40_000), yearStart, null))
    val usdCard = accounts.create(AccountInput("Карта USD", AccountType.CARD, USD, true, false, 30_000, yearStart, null))
    val savings = accounts.create(AccountInput("Накопительный", AccountType.DEPOSIT, AMD, false, false, amd(1_000_000), yearStart, null))

    suspend fun category(name: String, parent: CategoryId?, icon: String?, color: Int?, kind: CategoryKind = CategoryKind.EXPENSE) =
        categories.create(CategoryInput(parent, name, kind, false, color, icon))

    val home = category("Жильё", null, "home", 7)
    val rent = category("Аренда", home, "key", 7)
    val utilities = category("Коммунальные", home, "bolt", 7)
    val internet = category("Интернет", home, null, 2)
    val daily = category("Повседневное", null, "shopping_bag", 0)
    val groceries = category("Продукты", daily, "shopping_cart", 0)
    val cafe = category("Кафе", daily, "restaurant", 2)
    val transport = category("Транспорт", daily, "directions_car", 1)
    val subscriptions = category("Подписки", daily, "subscriptions", 4)
    val savingsGroup = category("Накопления", null, "savings", 5)
    val health = category("Здоровье", savingsGroup, "medication", 3)
    val vacation = category("Отпуск", savingsGroup, "beach_access", 5)
    val salary = category("Зарплата", null, "payments", 0, CategoryKind.INCOME)
    val cashback = category("Кэшбэк", null, "redeem", 1, CategoryKind.INCOME)

    val coffee = payees.create("Кофейня на Абовяна")
    val lavash = payees.create("Лаваш-бар")
    val pizza = payees.create("Пиццерия")
    val market = payees.create("Супермаркет «Север»")
    val taxi = payees.create("Такси")

    suspend fun expense(date: LocalDate, account: AccountId, minor: Long, category: CategoryId?, payee: PayeeId? = null, comment: String? = null) {
        operations.create(OperationInput(date, OperationDetails.Expense(account, minor, category, payee), comment, emptySet()))
    }
    suspend fun income(date: LocalDate, account: AccountId, minor: Long, category: CategoryId?, payee: PayeeId? = null) {
        operations.create(OperationInput(date, OperationDetails.Income(account, minor, category, payee), null, emptySet()))
    }

    // October: the budget starts, «Кафе» ends the month 4 100 ֏ over.
    income(LocalDate(2026, 10, 25), card, amd(850_000), salary)
    expense(LocalDate(2026, 10, 2), card, amd(200_000), rent)
    expense(LocalDate(2026, 10, 6), card, amd(12_000), utilities)
    expense(LocalDate(2026, 10, 9), card, amd(97_600), groceries, market)
    expense(LocalDate(2026, 10, 12), cash, amd(20_000), transport, taxi)
    expense(LocalDate(2026, 10, 18), card, amd(34_100), cafe, lavash)
    expense(LocalDate(2026, 10, 20), card, amd(5_500), health)
    budget.setAllocations(
        listOf(
            AllocationChange(rent, PREVIEW_START, Money(amd(200_000), AMD)),
            AllocationChange(utilities, PREVIEW_START, Money(amd(15_000), AMD)),
            AllocationChange(internet, PREVIEW_START, Money(amd(8_000), AMD)),
            AllocationChange(groceries, PREVIEW_START, Money(amd(110_000), AMD)),
            AllocationChange(cafe, PREVIEW_START, Money(amd(30_000), AMD)),
            AllocationChange(transport, PREVIEW_START, Money(amd(25_000), AMD)),
            AllocationChange(health, PREVIEW_START, Money(amd(25_500), AMD)),
            AllocationChange(vacation, PREVIEW_START, Money(amd(130_000), AMD)),
        ),
    )

    // November.
    income(LocalDate(2026, 11, 3), card, amd(3_200), cashback)
    income(LocalDate(2026, 11, 25), card, amd(850_000), salary)
    operations.create(
        OperationInput(LocalDate(2026, 11, 10), OperationDetails.Transfer(savings, amd(50_000), card, amd(50_000), null), null, emptySet()),
    )
    expense(LocalDate(2026, 11, 2), card, amd(200_000), rent)
    expense(LocalDate(2026, 11, 7), card, amd(12_000), utilities)
    expense(LocalDate(2026, 11, 4), card, amd(41_300), groceries, market)
    expense(LocalDate(2026, 11, 16), card, amd(57_300), groceries, market)
    expense(LocalDate(2026, 11, 5), cash, amd(9_400), transport, taxi)
    expense(LocalDate(2026, 11, 19), cash, amd(12_500), transport, taxi)
    expense(LocalDate(2026, 11, 12), card, amd(3_100), subscriptions, comment = "Музыка")
    expense(LocalDate(2026, 11, 21), card, amd(4_500), health)
    expense(LocalDate(2026, 11, 8), card, amd(4_500), cafe, coffee)
    expense(LocalDate(2026, 11, 15), usdCard, 2_480, cafe, pizza)
    expense(LocalDate(2026, 11, 22), cash, amd(8_200), cafe, lavash)
    expense(LocalDate(2026, 11, 26), card, amd(3_900), cafe, coffee)
    expense(LocalDate(2026, 11, 29), card, amd(6_300), cafe, coffee)
    expense(LocalDate(2026, 11, 13), card, amd(2_000), null, comment = "Подарок коллеге")
    income(LocalDate(2026, 11, 29), card, amd(1_200), cafe, pizza)
    budget.setAllocations(
        listOf(
            AllocationChange(rent, PREVIEW_MONTH, Money(amd(200_000), AMD)),
            AllocationChange(utilities, PREVIEW_MONTH, Money(amd(15_000), AMD)),
            AllocationChange(internet, PREVIEW_MONTH, Money(amd(8_000), AMD)),
            AllocationChange(groceries, PREVIEW_MONTH, Money(amd(110_000), AMD)),
            AllocationChange(cafe, PREVIEW_MONTH, Money(amd(30_000), AMD)),
            AllocationChange(transport, PREVIEW_MONTH, Money(amd(25_000), AMD)),
            AllocationChange(subscriptions, PREVIEW_MONTH, Money(amd(4_000), AMD)),
            AllocationChange(health, PREVIEW_MONTH, Money(amd(10_000), AMD)),
            AllocationChange(vacation, PREVIEW_MONTH, Money(VACATION_ALLOCATED, AMD)),
            AllocationChange(rent, YearMonth(2026, 12), Money(amd(200_000), AMD)),
            AllocationChange(groceries, YearMonth(2026, 12), Money(amd(110_000), AMD)),
        ),
    )

    var treeGroup: CategoryId? = null
    var treeInternet: CategoryId? = null
    if (scenario.isTree) {
        val group = category("Коммуналка", null, "home", 6)
        val internetChild = category("Интернет", group, "wifi", 2)
        val intercom = category("Домофон", group, "doorbell", 3)
        budget.setAllocations(listOf(AllocationChange(intercom, PREVIEW_START, Money(amd(500), AMD))))
        budget.setAllocations(
            listOf(
                AllocationChange(group, PREVIEW_MONTH, Money(amd(5_000), AMD)),
                AllocationChange(internetChild, PREVIEW_MONTH, Money(amd(8_000), AMD)),
                AllocationChange(intercom, PREVIEW_MONTH, Money(amd(1_000), AMD)),
            ),
        )
        expense(LocalDate(2026, 11, 9), card, amd(1_000), intercom)
        val internetSpent = when (scenario) {
            PreviewScenario.TreeShort -> 14_000L
            PreviewScenario.TreeOwnMinus -> 5_000L
            else -> 9_500L
        }
        expense(LocalDate(2026, 11, 14), card, amd(internetSpent), internetChild)
        if (scenario == PreviewScenario.TreeOwnMinus) expense(LocalDate(2026, 11, 20), card, amd(6_500), group)
        treeGroup = group
        treeInternet = internetChild
    }
    if (scenario != PreviewScenario.TreeNotice) koin.get<BudgetTreeNotice>().markSeen()

    // After «today»: neither of these may reach the expected incomes.
    expense(LocalDate(2026, 11, 30), card, amd(5_000), cafe, coffee)
    operations.create(
        OperationInput(LocalDate(2026, 11, 30), OperationDetails.Transfer(card, amd(10_000), cash, amd(10_000), null), null, emptySet()),
    )

    // The expected ones. Newer rows of one day come first in the budget, so they are created in reverse; the preview clock
    // steps on every reading, so no two rows share a creation time.
    val employer = payees.create("ООО «Арарат Софт»")
    val payday = LocalDate(2026, 11, 30)
    var archivedWithRemainder: CategoryId? = null
    when (scenario) {
        PreviewScenario.History -> {
            settings.setBudgetStartMonth(YearMonth(2026, 8))
            rates.upsert(ExchangeRateInput(LocalDate(2026, 1, 1), USD, AMD, FixedDecimal.parse("390"), RateSource.CBA))
            listOf(8 to 1L, 9 to 3L).forEach { (month, shift) ->
                expense(LocalDate(2026, month, 2), card, amd(200_000), rent)
                expense(LocalDate(2026, month, 7), card, amd(10_000 + shift * 700), utilities)
                expense(LocalDate(2026, month, 9), card, amd(80_000 + shift * 6_300), groceries, market)
                expense(LocalDate(2026, month, 12), cash, amd(14_000 + shift * 2_100), transport, taxi)
                expense(LocalDate(2026, month, 18), card, amd(21_000 + shift * 4_200), cafe, lavash)
                budget.setAllocations(
                    listOf(
                        AllocationChange(rent, YearMonth(2026, month), Money(amd(200_000), AMD)),
                        AllocationChange(utilities, YearMonth(2026, month), Money(amd(15_000), AMD)),
                        AllocationChange(groceries, YearMonth(2026, month), Money(amd(100_000), AMD)),
                        AllocationChange(transport, YearMonth(2026, month), Money(amd(22_000), AMD)),
                        AllocationChange(cafe, YearMonth(2026, month), Money(amd(30_000), AMD)),
                        AllocationChange(vacation, YearMonth(2026, month), Money(amd(40_000), AMD)),
                    ),
                )
            }
        }
        PreviewScenario.Plain -> {
            // «Химчистка» has nothing in November; «Старый абонемент» was allocated in October, then archived with its remainder (directly, so the remainder stays: the main list shows it).
            category("Химчистка", daily, "local_laundry_service", 3)
            val gym = category("Старый абонемент", daily, "fitness_center", 4)
            budget.setAllocations(listOf(AllocationChange(gym, PREVIEW_START, Money(amd(15_000), AMD))))
            archivedWithRemainder = gym
            categories.update(gym, CategoryInput(daily, "Старый абонемент", CategoryKind.EXPENSE, true, 4, "fitness_center"))
            // «Разовый курс»: allocated and spent to zero in November, then archived — the budget does not show it.
            val course = category("Разовый курс", daily, "school", 2)
            budget.setAllocations(listOf(AllocationChange(course, PREVIEW_MONTH, Money(amd(500), AMD))))
            expense(LocalDate(2026, 11, 14), card, amd(500), course)
            categories.update(course, CategoryInput(daily, "Разовый курс", CategoryKind.EXPENSE, true, 2, "school"))
            operations.create(
                OperationInput(payday, OperationDetails.Transfer(savings, amd(20_000), card, amd(20_000), null), null, emptySet()),
            )
            income(payday, card, amd(3_200), cashback)
        }
        PreviewScenario.Covers -> {
            income(payday, card, amd(3_200), cashback)
            income(payday, card, amd(850_000), salary, employer)
        }
        PreviewScenario.Short -> income(payday, card, amd(3_200), cashback)
        PreviewScenario.Overspent -> {
            expense(LocalDate(2026, 11, 27), card, amd(60_000), cafe, lavash)
            expense(LocalDate(2026, 11, 27), cash, amd(40_000), transport, taxi)
        }
        PreviewScenario.None, PreviewScenario.Tree, PreviewScenario.TreeShort, PreviewScenario.TreeNotice,
        PreviewScenario.TreeOwnMinus,
        -> Unit
        PreviewScenario.Recurring -> {
            fun monthly(start: LocalDate) = RecurrenceRule(start, null, PeriodUnit.MONTH, 1)
            // Музыка and Облако wait in December; «Зарплата» is overdue since 15 November and comes again on 15 December.
            recurring.create(
                RecurringOperationInput(OperationDetails.Expense(usdCard, 399, subscriptions, null), "Музыка", monthly(LocalDate(2026, 12, 5))),
            )
            recurring.create(
                RecurringOperationInput(OperationDetails.Expense(card, amd(1_200), subscriptions, null), "Облако", monthly(LocalDate(2026, 12, 20))),
            )
            recurring.create(
                RecurringOperationInput(OperationDetails.Expense(card, amd(200_000), rent, null), null, monthly(LocalDate(2026, 12, 10))),
            )
            recurring.create(
                RecurringOperationInput(OperationDetails.Income(card, amd(650_000), salary, employer), null, monthly(LocalDate(2026, 11, 15))),
            )
        }
    }

    if (scenario != PreviewScenario.Plain && scenario != PreviewScenario.History && scenario != PreviewScenario.Recurring && scenario != PreviewScenario.Overspent && !scenario.isTree) {
        // Allocate more to «Отпуск» until the free money of November is −11 190 ֏, as on the canvas.
        val snapshot = koin.get<BudgetService>().observeMonth(PREVIEW_MONTH).first() as BudgetSnapshot.Ready
        val free = (snapshot.month as BudgetMonth.Active).free.total.amountMinor
        budget.setAllocations(
            listOf(AllocationChange(vacation, PREVIEW_MONTH, Money(VACATION_ALLOCATED + free + amd(OVER_DRAMS), AMD))),
        )
    }
    return PreviewCategories(cafe, subscriptions, archivedWithRemainder, treeGroup, treeInternet)
}

