package app.moneta.feature.operations.preview

import app.moneta.core.budget.BudgetService
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import org.koin.core.Koin

internal class PreviewAuthors : AuthorDirectory {
    val names = MutableStateFlow<Map<AuthorId, String>>(emptyMap())

    override fun observeNames(): Flow<Map<AuthorId, String>> = names
}

internal class PreviewWideIds(
    val purchase: OperationId,
    val uncategorized: OperationId,
    val foreign: OperationId,
    val exchange: OperationId,
    val debt: OperationId,
    val reconciled: OperationId,
    val overdue: OccurrenceKey,
    /** An expense in dollars. */
    val abroad: OperationId,
    /** Payments of the month that wait. */
    val waiting: List<OccurrenceKey>,
)

/** On top of [seedPreviewData]: a month of every kind of operation the table can show. No real data. */
internal suspend fun seedWidePreviewData(koin: Koin, today: LocalDate): PreviewWideIds {
    val operations = koin.get<OperationRepository>()
    val categories = koin.get<CategoryRepository>()
    val payees = koin.get<PayeeRepository>()
    val tags = koin.get<TagRepository>()
    val accounts = koin.get<AccountRepository>().observeAccounts().first().associate { it.name to it.id }
    val byName = categories.observeCategories().first().associate { it.name to it.id }
    val card = accounts.getValue("Карта Ameria")
    val cash = accounts.getValue("Наличные")
    val usdCard = accounts.getValue("Карта USD")
    val deposit = accounts.getValue("Вклад")
    val daily = byName.getValue("Продукты")
    val salary = byName.getValue("Зарплата")
    val eatingOut = categories.create(CategoryInput(null, "Кафе и рестораны", CategoryKind.EXPENSE, false, 5, "restaurant"))
    val clothes = categories.create(CategoryInput(null, "Одежда", CategoryKind.EXPENSE, false, 6, "checkroom"))
    val taxi = categories.create(CategoryInput(null, "Такси", CategoryKind.EXPENSE, false, 1, "local_taxi"))
    val ai = tags.create(TagInput("ai", false))
    val trip = tags.create(TagInput("отпуск", false))
    val market = checkNotNull(payees.findByName("Супермаркет «Север»"))
    val coffee = payees.create("Кофейня на углу")
    val shop = payees.create("Магазин одежды с очень длинным названием")
    val pharmacy = payees.create("Аптека")
    val driver = payees.create("Такси")
    val friend = payees.create("Аня")

    suspend fun add(daysAgo: Int, details: OperationDetails, comment: String? = null, tagIds: Set<TagId> = emptySet()): OperationId =
        operations.create(OperationInput(today.minus(DatePeriod(days = daysAgo)), details, comment, tagIds))

    fun expense(account: AccountId, drams: Long, category: CategoryId?, payee: PayeeId?) =
        OperationDetails.Expense(account, drams * 100, category, payee)

    listOf(3 to 18_400L, 6 to 9_750L, 9 to 22_100L, 13 to 12_300L, 17 to 7_890L, 20 to 31_200L).forEach { (day, sum) ->
        add(day, expense(card, sum, daily, market))
    }
    listOf(1, 2, 4, 5, 8, 10, 11, 14, 16, 18, 19, 22).forEach { day -> add(day, expense(cash, 900L + day * 130, eatingOut, coffee), "капучино") }
    listOf(2, 7, 12, 15, 21).forEach { day -> add(day, expense(card, 1_200L + day * 90, taxi, driver)) }
    listOf(363 to 5_400L, 363 to 8_900L, 350 to 12_000L).forEach { (day, sum) -> add(day, expense(card, sum, daily, market)) }
    val purchase = add(0, expense(card, 14_600, daily, market), "на выходные", setOf(ai))
    val uncategorized = add(0, expense(card, 4_300, null, market))
    add(1, expense(card, 6_150, null, pharmacy), "витамины")
    val foreign = add(
        1, OperationDetails.Expense(card, 780_000, clothes, shop, Money(2_000, CurrencyCode("USD")), ConversionSource.IMPORT), "куртка", setOf(trip),
    )
    add(3, OperationDetails.Income(card, 520_000, clothes, shop), "вернули за куртку")
    val exchange = add(4, OperationDetails.Transfer(card, 3_900_000, usdCard, 10_000, null))
    add(5, OperationDetails.Transfer(card, 5_000_000, deposit, 5_000_000, null), "отложить")
    add(6, OperationDetails.Transfer(card, 2_000_000, cash, 2_000_000, null))
    val debt = add(7, OperationDetails.Debt(card, 1_500_000, DebtDirection.GIVEN, friend, null), "до зарплаты")
    add(8, OperationDetails.Debt(cash, 300_000, DebtDirection.RECEIVED, friend))
    val reconciled = add(9, expense(card, 27_300, clothes, shop), "сверено")
    operations.markReconciled(setOf(reconciled))
    add(11, OperationDetails.Income(card, 65_000_000, salary, null), "за ноябрь")
    val abroad = add(12, OperationDetails.Expense(usdCard, 1_299, taxi, driver), "из аэропорта", setOf(trip, ai))

    val budget = koin.get<BudgetService>()
    listOf(daily to 250_000L, eatingOut to 40_000L, clothes to 20_000L).forEach { (category, drams) ->
        budget.setAllocated(category, YearMonth(today.year, today.month), Money(drams * 100, CurrencyCode("AMD")))
    }
    val author = operations.observeOperation(purchase).first()!!.meta.authorId
    koin.get<PreviewAuthors>().names.value = mapOf(author to "Вера")
    val awaiting = koin.get<RecurringPlanner>().observeAwaiting().first()
    val overdue = awaiting.first { it.date < today }
    return PreviewWideIds(purchase, uncategorized, foreign, exchange, debt, reconciled, overdue.key, abroad, awaiting.map { it.key })
}
