package app.moneta.ios.demo

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Operations in the database after [DemoFamily.fill], waiting payments not counted. */
const val DEMO_OPERATIONS = 5_000

private const val SEED = 20_261_229
private const val MONTHS = 36
private const val LOAN_MINOR = 300_000_000L
private const val LOAN_PAYMENT = 6_980_500L
private const val LOAN_RATE = 14
private const val LOAN_DAY = 28

/** The payments already made. */
private const val LOAN_PAID = 11
private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

private fun amd(drams: Long): Long = drams * 100

/** A place of everyday spending: whole drams between [from] and [to], hundreds. */
private class Place(val name: String, val category: String, val from: Int, val to: Int, val weight: Int, val comment: String? = null)

private val places = listOf(
    Place("Супермаркет «Север»", "Продукты", 3_000, 24_000, 16),
    Place("Рынок на площади", "Продукты", 2_000, 14_000, 8, "овощи"),
    Place("Пекарня «Колос»", "Продукты", 400, 2_600, 9),
    Place("Кофейня «Угол»", "Кафе", 900, 3_800, 12),
    Place("Ресторан «Веранда»", "Кафе", 8_000, 32_000, 3, "ужин"),
    Place("Такси", "Такси", 600, 3_200, 10),
    Place("Автобус и метро", "Общественный транспорт", 100, 300, 7),
    Place("Заправка «Маяк»", "Бензин", 8_000, 18_000, 2),
    Place("Аптека «Ромашка»", "Лекарства", 1_200, 12_000, 3),
    Place("Книжный «Полка»", "Книги", 2_500, 11_000, 1),
    Place("Кинотеатр «Луч»", "Развлечения", 2_500, 8_000, 2),
    Place("Одежда «Нитка»", "Одежда", 7_000, 45_000, 1),
    Place("Хозтовары «Гвоздь»", "Для дома", 1_500, 16_000, 2),
    Place("Зоомагазин «Хвост»", "Кот", 3_000, 13_000, 2, "корм"),
)

private class Draft(val date: LocalDate, val details: OperationDetails, val comment: String? = null, val tags: Set<TagId> = emptySet())

/**
 * An invented family with [MONTHS] months of history: the same for the same `today`, except the ids of the records. The caller's graph
 * must have the same «today» too. No real data.
 */
class DemoFamily(
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val payees: PayeeRepository,
    private val tags: TagRepository,
    private val operations: OperationRepository,
    private val recurring: RecurringOperationRepository,
    private val budget: BudgetRepository,
    private val rates: ExchangeRateRepository,
    private val goals: SavingsGoalRepository,
) {
    /** Fills an empty database. */
    @Throws(Exception::class)
    suspend fun fill(today: LocalDate) {
        val random = Random(SEED)
        val thisMonth = LocalDate(today.year, today.month, 1)
        val start = thisMonth.minus(MONTHS, DateTimeUnit.MONTH)
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(YearMonth(start.year, start.month))
        rates.upsert(ExchangeRateInput(start, USD, AMD, FixedDecimal.parse("390"), RateSource.CBA))

        suspend fun account(name: String, type: AccountType, currency: CurrencyCode, inBudget: Boolean, minor: Long, terms: LoanTerms? = null, from: LocalDate = start) =
            inOrder { accounts.create(AccountInput(name, type, currency, inBudget, false, minor, from, terms)) }
        val card = account("Общая карта", AccountType.CARD, AMD, true, amd(1_600_000))
        val cash = account("Наличные", AccountType.CASH, AMD, true, amd(150_000))
        val dollars = account("Карта USD", AccountType.CARD, USD, true, 300_000)
        val opened = LocalDate(today.year - 1, 6, 15)
        val deposit = account(
            "Вклад", AccountType.DEPOSIT, AMD, false, amd(2_000_000),
            LoanTerms(FixedDecimal.parse("9"), opened, 24, PeriodUnit.MONTH, capitalization = true, payoffStep = 1, payoffUnit = PeriodUnit.MONTH),
        )
        val issued = LocalDate(today.year, today.month, LOAN_DAY).minus(LOAN_PAID + 1, DateTimeUnit.MONTH)
        val loan = account(
            "Кредит на машину", AccountType.LOAN, AMD, false, -LOAN_MINOR,
            LoanTerms(FixedDecimal.parse(LOAN_RATE.toString()), issued, 60, PeriodUnit.MONTH, capitalization = false, payoffStep = null, payoffUnit = null), issued,
        )
        accounts.updatePlanning(loan, goal = null, loanPlan = LoanPlan(LOAN_MINOR, LoanPaymentKind.ANNUITY, null))
        accounts.updateRateSettings(card, Bank.ARDSHINBANK, PaymentSystem.VISA)
        inOrder { accounts.create(AccountInput("Старая карта", AccountType.CARD, AMD, true, true, 0, start, null)) }

        val named = mutableMapOf<String, CategoryId>()
        suspend fun category(name: String, parent: String?, icon: String, color: Int, kind: CategoryKind = CategoryKind.EXPENSE) {
            named[name] = inOrder { categories.create(CategoryInput(parent?.let(named::getValue), name, kind, false, color, icon)) }
        }
        category("Еда", null, "restaurant", 0)
        category("Продукты", "Еда", "shopping_cart", 0)
        category("Кафе", "Еда", "local_cafe", 0)
        category("Транспорт", null, "directions_car", 2)
        category("Такси", "Транспорт", "local_taxi", 2)
        category("Общественный транспорт", "Транспорт", "directions_bus", 2)
        category("Бензин", "Транспорт", "local_gas_station", 2)
        category("Жильё", null, "home", 7)
        category("Аренда", "Жильё", "key", 7)
        category("Коммунальные", "Жильё", "bolt", 7)
        category("Интернет", "Жильё", "wifi", 7)
        category("Для дома", "Жильё", "chair", 7)
        category("Здоровье", null, "medication", 3)
        category("Лекарства", "Здоровье", "medication", 3)
        category("Бассейн", "Здоровье", "pool", 3)
        category("Развлечения", null, "movie", 4)
        category("Книги", null, "menu_book", 4)
        category("Одежда", null, "checkroom", 5)
        category("Кот", null, "pets", 1)
        category("Подписки", null, "subscriptions", 4)
        category("Кредит", null, "account_balance", 6)
        category("Зарплата", null, "payments", 0, CategoryKind.INCOME)
        category("Проценты", null, "savings", 0, CategoryKind.INCOME)

        val people = mutableMapOf<String, PayeeId>()
        for (name in places.map { it.name } + listOf("Арендодатель", "Коммунальная служба", "Провайдер", "Работа", "Музыка онлайн", "Арам", "Лилит", "Нина", "Сурен")) {
            people[name] = inOrder { payees.create(name) }
        }
        val holiday = inOrder { tags.create(TagInput("Отпуск", false)) }
        val guests = inOrder { tags.create(TagInput("Гости", false)) }

        fun expense(date: LocalDate, account: AccountId, drams: Long, category: String, payee: String, comment: String? = null) =
            Draft(date, OperationDetails.Expense(account, amd(drams), named.getValue(category), people.getValue(payee)), comment)

        val drafts = mutableListOf<Draft>()
        for (index in 0..MONTHS) {
            val month = start.plus(index, DateTimeUnit.MONTH)
            fun day(number: Int) = month.plus(number - 1, DateTimeUnit.DAY)
            drafts += listOf(
                Draft(day(1), OperationDetails.Transfer(card, amd(65_000), cash, amd(65_000), null)),
                expense(day(3), card, 220_000, "Аренда", "Арендодатель"),
                expense(day(7), card, 4_000L * (month.month.ordinal % 5) + 14_000, "Коммунальные", "Коммунальная служба"),
                expense(day(9), card, 7_500, "Интернет", "Провайдер"),
                Draft(day(5), OperationDetails.Income(card, amd(640_000), named.getValue("Зарплата"), people.getValue("Работа"))),
                Draft(day(20), OperationDetails.Income(card, amd(610_000), named.getValue("Зарплата"), people.getValue("Работа"))),
                Draft(day(12), OperationDetails.Expense(dollars, 1_099, named.getValue("Подписки"), people.getValue("Музыка онлайн"))),
                Draft(day(21), OperationDetails.Transfer(card, amd(90_000), deposit, amd(90_000), null)),
                Draft(day(25), OperationDetails.Income(deposit, amd(16_000), named.getValue("Проценты"), null)),
                Draft(
                    day(15),
                    OperationDetails.Expense(card, amd(9_750), named.getValue("Книги"), null, Money(2_500, USD), ConversionSource.BANK_CARD),
                    "заказ из-за границы",
                ),
            )
        }
        drafts += Draft(today.minus(70, DateTimeUnit.DAY), OperationDetails.Debt(card, amd(80_000), DebtDirection.GIVEN, people.getValue("Арам")))
        drafts += Draft(today.minus(20, DateTimeUnit.DAY), OperationDetails.Debt(card, amd(30_000), DebtDirection.RECEIVED, people.getValue("Арам")))
        drafts += Draft(today.minus(35, DateTimeUnit.DAY), OperationDetails.Debt(card, amd(45_000), DebtDirection.RECEIVED, people.getValue("Лилит")))
        fun debt(daysAgo: Int, account: AccountId, minor: Long, direction: DebtDirection, person: String) =
            Draft(today.minus(daysAgo, DateTimeUnit.DAY), OperationDetails.Debt(account, minor, direction, people.getValue(person)))
        drafts += debt(90, card, amd(20_000), DebtDirection.GIVEN, "Нина")
        drafts += debt(40, card, amd(20_000), DebtDirection.RECEIVED, "Нина")
        drafts += debt(36, dollars, 15_000, DebtDirection.GIVEN, "Сурен")
        drafts += loanPayments(issued, card, loan, named.getValue("Кредит"))
        drafts.removeAll { it.date > today }

        val days = start.daysUntil(today) + 1
        val everyday = DEMO_OPERATIONS - drafts.size
        val lots = places.flatMap { place -> List(place.weight) { place } }
        repeat(everyday) { index ->
            // From today backwards, so today and yesterday are never empty.
            val date = today.minus((index.toLong() * days / everyday).toInt(), DateTimeUnit.DAY)
            val place = lots[random.nextInt(lots.size)]
            val drams = random.nextInt(place.from / 100, place.to / 100 + 1) * 100L
            val account = if (drams <= 3_000 && random.nextInt(3) != 0) cash else card
            val category = named.getValue(place.category).takeUnless { index in uncategorized }
            val tag = when (random.nextInt(60)) {
                0 -> setOf(holiday)
                1 -> setOf(guests)
                else -> emptySet()
            }
            val comment = place.comment.takeIf { random.nextInt(4) == 0 }
            drafts += Draft(date, OperationDetails.Expense(account, amd(drams), category, people.getValue(place.name)), comment, tag)
        }

        operations.createAll(
            drafts.withIndex().sortedWith(compareBy({ it.value.date }, { it.index })).groupBy { it.value.date }.flatMap { (date, ofDay) ->
                val morning = date.atStartOfDayIn(TimeZone.UTC)
                ofDay.mapIndexed { place, (_, draft) ->
                    NewOperation(OperationInput(date, draft.details, draft.comment, draft.tags), null, null, null, morning + place.minutes)
                }
            },
        )
        allocate(drafts, YearMonth(today.year, today.month), dollars, loan, named.getValue("Кафе"))
        planPayments(today, card, cash, named, people)
        payLoan(today, card, loan, named.getValue("Кредит"))
        saveUp(today, deposit)
    }

    /** Every month the bank adds the interest and the family pays the annuity: the debt falls by the difference. */
    private fun loanPayments(issued: LocalDate, card: AccountId, loan: AccountId, category: CategoryId): List<Draft> {
        var left = LOAN_MINOR
        return (1..LOAN_PAID).flatMap { index ->
            val day = issued.plus(index, DateTimeUnit.MONTH)
            val interest = left * LOAN_RATE / 1_200 / 100 * 100
            left += interest - LOAN_PAYMENT
            listOf(
                Draft(day, OperationDetails.Expense(loan, interest, category, null), "проценты банка"),
                Draft(day, OperationDetails.Transfer(card, LOAN_PAYMENT, loan, LOAN_PAYMENT, category)),
            )
        }
    }

    /** The payment of this month is not made yet. */
    private suspend fun payLoan(today: LocalDate, card: AccountId, loan: AccountId, category: CategoryId) {
        budget.setAllocations(listOf(AllocationChange(category, YearMonth(today.year, today.month), Money(LOAN_PAYMENT, AMD))))
        val rule = RecurrenceRule(LocalDate(today.year, today.month, LOAN_DAY), null, PeriodUnit.MONTH, 1, monthDay = LOAN_DAY)
        inOrder { recurring.create(RecurringOperationInput(OperationDetails.Transfer(card, LOAN_PAYMENT, loan, LOAN_PAYMENT, category), "Платёж по кредиту", rule)) }
    }

    /** Two goals of the deposit; a part of its money is laid out to none. */
    private suspend fun saveUp(today: LocalDate, deposit: AccountId) {
        val home = inOrder { goals.create(deposit, SavingsGoalInput("Первый взнос", amd(8_000_000), LocalDate(today.year + 1, 12, 31))) }
        val trip = inOrder { goals.create(deposit, SavingsGoalInput("Отпуск", amd(600_000), LocalDate(today.year + 1, 6, 30))) }
        goals.move(today.minus(8, DateTimeUnit.DAY), mapOf(home to amd(4_000_000), trip to amd(450_000)))
    }

    /** The past months cover what was spent; this month has round sums, and «Кафе» gets less than it has spent. */
    private suspend fun allocate(drafts: List<Draft>, current: YearMonth, dollars: AccountId, loan: AccountId, cafe: CategoryId) {
        val spent = mutableMapOf<Pair<YearMonth, CategoryId>, Long>()
        drafts.forEach { draft ->
            val transfer = draft.details as? OperationDetails.Transfer
            transfer?.categoryId?.let { category ->
                val key = YearMonth(draft.date.year, draft.date.month) to category
                spent[key] = (spent[key] ?: 0) + transfer.fromAmountMinor
            }
            // The interest is taken on the account of the loan, outside the budget.
            val expense = (draft.details as? OperationDetails.Expense)?.takeIf { it.accountId != loan } ?: return@forEach
            val category = expense.categoryId ?: return@forEach
            val minor = if (expense.accountId == dollars) expense.amountMinor * 390 else expense.amountMinor
            val key = YearMonth(draft.date.year, draft.date.month) to category
            spent[key] = (spent[key] ?: 0) + minor
        }
        budget.setAllocations(
            spent.map { (key, minor) ->
                val (month, category) = key
                val step = amd(1_000)
                val covered = (minor + step - 1) / step * step
                val amount = when {
                    month != current -> covered
                    category == cafe -> minor / 2 / step * step
                    else -> covered + amd(12_000)
                }
                AllocationChange(category, month, Money(amount, AMD))
            },
        )
    }

    /** Two payments wait for «Провести», the others are ahead; one of them is a one-off. */
    private suspend fun planPayments(
        today: LocalDate,
        card: AccountId,
        cash: AccountId,
        named: Map<String, CategoryId>,
        people: Map<String, PayeeId>,
    ) {
        suspend fun rule(first: LocalDate, account: AccountId, drams: Long, category: String, payee: String?, unit: PeriodUnit, comment: String? = null, count: Int? = null) =
            inOrder {
                val details = OperationDetails.Expense(account, amd(drams), named.getValue(category), payee?.let(people::getValue))
                recurring.create(RecurringOperationInput(details, comment, RecurrenceRule(first, null, unit, 1, count = count)))
            }
        rule(today.minus(2, DateTimeUnit.DAY), card, 18_000, "Коммунальные", "Коммунальная служба", PeriodUnit.MONTH)
        rule(today, cash, 5_000, "Бассейн", null, PeriodUnit.WEEK)
        rule(today.plus(3, DateTimeUnit.DAY), card, 7_500, "Интернет", "Провайдер", PeriodUnit.MONTH)
        rule(today.plus(5, DateTimeUnit.DAY), card, 220_000, "Аренда", "Арендодатель", PeriodUnit.MONTH)
        rule(today.plus(8, DateTimeUnit.DAY), card, 24_000, "Одежда", "Одежда «Нитка»", PeriodUnit.MONTH, "зимние ботинки", count = 1)
    }

    /** Records made in one millisecond come back in the order of their random ids. */
    private suspend fun <T> inOrder(create: suspend () -> T): T = create().also { withContext(Dispatchers.Default) { delay(2) } }

    private companion object {
        /** Everyday operations left without a category, counted from today. */
        val uncategorized = setOf(1, 6, 13, 21, 34)
    }
}
