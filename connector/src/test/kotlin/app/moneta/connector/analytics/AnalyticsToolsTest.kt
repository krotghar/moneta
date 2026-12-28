package app.moneta.connector.analytics

import app.moneta.connector.AMD
import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.accountInput
import app.moneta.connector.principal
import app.moneta.connector.replica.Replicas
import app.moneta.connector.tool.MAX_RESPONSE_CHARS
import app.moneta.connector.tool.money
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.IncomeExpense
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.ageOfMoney
import app.moneta.core.analytics.report.capital
import app.moneta.core.analytics.report.categories
import app.moneta.core.analytics.report.category
import app.moneta.core.analytics.report.compare
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.analytics.report.pace
import app.moneta.core.analytics.report.payees
import app.moneta.core.analytics.report.periodReview
import app.moneta.core.analytics.report.recurring
import app.moneta.core.analytics.report.top
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.sync.protocol.api.OfficialRateDto
import app.moneta.sync.protocol.api.OfficialRateSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.properties.Delegates
import kotlin.test.Test
import kotlin.test.assertEquals

private val USD = CurrencyCode("USD")
private val MARCH = AnalyticsPeriod.Month(YearMonth(2030, 3))
private val FEBRUARY = AnalyticsPeriod.Month(YearMonth(2030, 2))
private val FEBRUARY_ARGS = arrayOf("from" to "2030-02-01", "to" to "2030-02-28")

/** Сегодня — 17 марта 2030. */
class AnalyticsToolsTest {
    private val harness = Harness()
    private val alice = principal()
    private var card: AccountId by Delegates.notNull()
    private var dollars: AccountId by Delegates.notNull()
    private var deposit: AccountId by Delegates.notNull()
    private var food: CategoryId by Delegates.notNull()
    private var cafe: CategoryId by Delegates.notNull()
    private var leisure: CategoryId by Delegates.notNull()
    private var friend: PayeeId by Delegates.notNull()

    private fun rate(date: String, drams: Long) = OfficialRateDto(date, "USD", drams * 10_000_000_000, OfficialRateSource.CBA, harness.clock.millis)

    private suspend fun seed(rates: List<OfficialRateDto> = listOf(rate("2030-01-01", 400), rate("2030-03-15", 500))) {
        harness.backend.rates[alice.familyId] = rates
        harness.seed(alice) { koin ->
            val settings = koin.get<SettingsRepository>()
            settings.setMainCurrency(AMD)
            settings.setBudgetStartMonth(YearMonth(2030, 1))
            val accounts = koin.get<AccountRepository>()
            card = accounts.create(accountInput("Карта", 100_000_000))
            dollars = accounts.create(accountInput("Доллары", 100_000, USD))
            deposit = accounts.create(accountInput("Вклад", 5_000_000).copy(inBudget = false))
            val categories = koin.get<CategoryRepository>()
            suspend fun category(name: String, kind: CategoryKind, parent: CategoryId? = null) =
                categories.create(CategoryInput(parent, name, kind, archived = false, color = null, icon = null))
            food = category("Еда", CategoryKind.EXPENSE)
            cafe = category("Кафе", CategoryKind.EXPENSE, food)
            leisure = category("Подписки", CategoryKind.EXPENSE)
            val salary = category("Зарплата", CategoryKind.INCOME)
            val payees = koin.get<PayeeRepository>()
            val shop = payees.create("Магазин")
            friend = payees.create("Арам")
            val operations = koin.get<OperationRepository>()
            suspend fun add(month: Int, day: Int, details: OperationDetails, comment: String? = null) =
                operations.create(OperationInput(LocalDate(2030, month, day), details, comment, emptySet()))
            for (month in 1..3) {
                add(month, 1, OperationDetails.Income(card, 50_000_000, salary, null))
                add(month, 5, OperationDetails.Expense(card, 300_000, leisure, null), "Музыка")
                add(month, 7, OperationDetails.Expense(card, 2_000_000L * month, food, shop))
                add(month, 8, OperationDetails.Expense(dollars, 1_000, cafe, null))
            }
            for (day in 9..12) add(3, day, OperationDetails.Expense(card, 111_100, cafe, shop))
            add(2, 20, OperationDetails.Expense(card, 9_000_000, null, null))
            add(3, 13, OperationDetails.Income(card, 500_000, food, shop))
            add(3, 14, OperationDetails.Transfer(card, 10_000_000, deposit, 10_000_000, null))
            add(3, 14, OperationDetails.Debt(card, 700_000, DebtDirection.GIVEN, friend))
            add(3, 16, OperationDetails.Debt(card, 200_000, DebtDirection.RECEIVED, friend), "вернул часть")
            add(3, 17, OperationDetails.Debt(dollars, 5_000, DebtDirection.RECEIVED, friend))
            koin.get<BudgetRepository>().setAllocations(
                listOf(AllocationChange(food, YearMonth(2030, 3), Money(7_000_000, AMD)), AllocationChange(cafe, YearMonth(2030, 3), Money(500_000, AMD))),
            )
        }
    }

    /** Книга второго устройства: те же функции, что рисуют экраны. */
    private suspend fun phoneBook(): AnalyticsBook {
        lateinit var book: AnalyticsBook
        harness.seed(alice) { book = (it.get<AnalyticsService>().observeBook().first() as AnalyticsState.Ready).book }
        return book
    }

    private suspend fun report(name: String, vararg args: Pair<String, String>): Reply = harness.call(alice, getReport, "report" to name, *args)

    private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content
    private fun JsonObject.texts(vararg names: String): List<String?> = names.map { text(it) }
    private fun Reply.rows(name: String): List<JsonObject> = json.getValue(name).jsonArray.map { it.jsonObject }

    private fun name(id: CategoryId?): String = when (id) {
        food -> "Еда"
        cafe -> "Еда / Кафе"
        leisure -> "Подписки"
        else -> "Без категории"
    }

    @Test
    fun `WHEN categories are asked EXPECT the figures of the app for both comparisons`() = runBlocking {
        // Prepare
        seed()
        val book = phoneBook()
        fun figures(base: ComparisonBase, period: AnalyticsPeriod) = book.categories(period, base).let { report ->
            listOf(money(report.total), report.baseTotal?.let(::money)) to
                report.rows.map { listOf(name(it.categoryId), money(it.amount), it.operationCount.toString(), it.delta?.let { delta -> money(delta.diff) }) }
        }
        val expected = listOf(figures(ComparisonBase.PREVIOUS, MARCH), figures(ComparisonBase.AVERAGE_3, FEBRUARY))

        // Do
        val replies = listOf(report("categories"), report("categories", *FEBRUARY_ARGS, "base" to "average_3"))
        val actual = replies.map { reply ->
            reply.json.texts("total_amount", "before") to reply.rows("categories").map { it.texts("category", "amount", "operations", "diff") }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one category is asked EXPECT its subcategories and months as in the app`() = runBlocking {
        // Prepare
        seed()
        val detail = phoneBook().category(food, MARCH, ComparisonBase.PREVIOUS)
        val expected = listOf(
            money(detail.amount), detail.subcategories.map { (if (it.isParentItself) "Без подкатегории" else name(it.categoryId)) to money(it.amount) },
            detail.months.map { it.month.toString() to money(it.amount) },
        )

        // Do
        val reply = report("categories", "category" to "еда")
        val actual = listOf(
            reply.json.text("total_amount"), reply.rows("subcategories").map { it.text("category") to it.text("amount") },
            reply.rows("months").map { it.text("month") to it.text("amount") },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pace is asked EXPECT the envelopes of the app`() = runBlocking {
        // Prepare
        seed()
        val pace = phoneBook().pace(MARCH)
        val expected = listOf(
            money(pace.spent), money(pace.baseThroughDay!!), pace.baseDate.toString(), money(pace.uncategorizedSpent),
            pace.envelopes.map { listOf(name(it.categoryId), money(it.budget), money(it.spent), money(it.budget - it.spent), it.status.name.lowercase()) }.toSet(),
        )

        // Do
        val reply = report("pace")
        val base = reply.json.getValue("compared_with").jsonObject
        val actual = listOf(
            reply.json.text("spent"), base.text("before"), base.text("through"), reply.json.text("spent_without_category"),
            reply.rows("envelopes").map { it.texts("category", "had", "spent", "left", "status") }.toSet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incomes and expenses are asked EXPECT savings apart from expenses, newest month first`() = runBlocking {
        // Prepare
        seed()
        val report = phoneBook().incomeExpense(MARCH, 24)
        fun figures(values: IncomeExpense) =
            listOf(money(values.income), money(values.expense), money(values.savings), money(values.savingsTransfers))
        val months = report.months.filter { it.month >= YearMonth(2030, 1) }.asReversed().map { figures(it.values) }
        val expected = listOf(figures(report.totals), months, "100000.00 AMD", percent(report.averageSavingsRate!!).toString())

        // Do
        val reply = report("income_expense")
        val keys = arrayOf("income", "expense", "saved", "moved_to_savings")
        val total = reply.json.getValue("totals").jsonObject
        val actual = listOf(total.texts(*keys), reply.rows("months").map { it.texts(*keys) }, total.text("moved_to_savings"), reply.json.text("average_saved_percent"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN periods are compared EXPECT the changes of the app`() = runBlocking {
        // Prepare
        seed()
        val compare = phoneBook().compare(MARCH)
        val expected = listOf(
            money(compare.current), money(compare.delta!!.diff),
            (compare.increased + compare.decreased).map { name(it.categoryId) to money(it.delta.diff) }.toSet(), "2030-02-01", "2030-02-17",
        )

        // Do
        val reply = report("compare")
        val base = reply.json.getValue("compared_with").jsonObject
        val actual = listOf(
            reply.json.text("total_amount"), reply.json.text("diff"), reply.rows("changes").map { it.text("category") to it.text("diff") }.toSet(),
            base.text("from"), base.text("to"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees are asked EXPECT expenses and incomes as in the app`() = runBlocking {
        // Prepare
        seed()
        val book = phoneBook()
        val expected = TopKind.entries.map { kind ->
            book.payees(MARCH, kind).let { report ->
                money(report.total) to report.rows.map { listOf(money(it.amount), it.operationCount.toString(), it.averageTicket?.let(::money)) }
            }
        } + ("last" to "Без получателя")

        // Do
        val replies = listOf(report("payees"), report("payees", "kind" to "incomes"))
        val actual = replies.map { reply -> reply.json.text("total_amount") to reply.rows("payees").map { it.texts("amount", "operations", "average") } } +
            ("last" to replies.first().rows("payees").last().text("payee"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the biggest expenses are asked EXPECT the operations of the app up to the limit`() = runBlocking {
        // Prepare
        seed()
        val top = phoneBook().top(MARCH, limit = 3)
        val expected = listOf(money(top.total), money(top.topSum), top.rows.map { it.flow.operationId.value.toString() to money(it.flow.amount) })

        // Do
        val reply = report("top", "limit" to "3")
        val actual = listOf(reply.json.text("total_amount"), reply.json.text("shown_sum"), reply.rows("operations").map { it.text("id") to it.text("amount") })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the capital is asked EXPECT the parts of the app on that date`() = runBlocking {
        // Prepare
        seed()
        val book = phoneBook()
        val expected = listOf(MARCH, FEBRUARY).map { period ->
            book.capital(period).let { report ->
                listOf(
                    report.asOf.toString(), money(report.total), money(report.changeSinceMonthStart), money(report.composition.budgetAccounts.amount),
                    money(report.composition.debts),
                ) to report.composition.offBudget.map { "Вклад" to money(it.amount) }
            }
        }

        // Do
        val actual = listOf(report("capital"), report("capital", *FEBRUARY_ARGS)).map { reply ->
            reply.json.texts("as_of", "total_amount", "change_since_month_start", "budget_accounts", "lent_minus_borrowed") to
                reply.rows("other_accounts").map { it.text("account") to it.text("amount") }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the review is asked EXPECT the records of the app`() = runBlocking {
        // Prepare
        seed()
        val review = phoneBook().periodReview(FEBRUARY)
        val expected = listOf(
            money(review.totals.expense), money(review.baseTotals!!.expense), money(review.biggestExpense!!.flow.amount), review.records.maxDay!!.date.toString(),
            review.records.noSpendDays.toString(), name(review.rising!!.categoryId),
        )

        // Do
        val json = report("review", *FEBRUARY_ARGS).json
        fun part(name: String) = json.getValue(name).jsonObject
        val actual = listOf(
            part("totals").text("expense"), part("totals_before").text("expense"), part("biggest_expense").text("amount"), part("most_expensive_day").text("date"),
            json.text("days_without_spending"), part("grew_most").text("category"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the age of money and the subscriptions are asked EXPECT the figures of the app`() = runBlocking {
        // Prepare
        seed()
        val book = phoneBook()
        val pattern = book.recurring().patterns.first { it.comment == "Музыка" }
        val expected = listOf(
            book.ageOfMoney().current.days.toString(), book.recurring().patterns.size.toString(),
            listOf("Подписки", "month", "3000.00 AMD", money(pattern.annualCost!!), "false"),
        )

        // Do
        val subscriptions = report("subscriptions")
        val music = subscriptions.rows("subscriptions").first { it.text("comment") == "Музыка" }
        val actual = listOf(
            report("age_of_money").json.text("days"), subscriptions.json.text("count"), music.texts("category", "every", "amount", "annual_cost", "in_recurring"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates are missing EXPECT each report to count only what its figures lost`() = runBlocking {
        // Prepare
        seed(rates = listOf(rate("2030-03-15", 500)))
        val expected = mapOf(
            "pace" to "3", "age_of_money" to "3", "subscriptions" to "3", "income_expense" to "3", "review" to "3",
            "categories" to "2", "compare" to "2", "payees" to "2", "top" to "1", "capital" to null,
        )

        // Do
        val actual = expected.keys.associateWith { report(it).json.getValue("incomplete").jsonObject.text("operations") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only to is given EXPECT the capital on that date`() = runBlocking {
        // Prepare
        seed()
        val expected = listOf("2030-02-10", money(phoneBook().capital(AnalyticsPeriod.Custom(LocalDate(2030, 2, 10), LocalDate(2030, 2, 10))).total))

        // Do
        val actual = report("capital", "to" to "2030-02-10").json.texts("as_of", "total_amount")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the base is an average or a year ago EXPECT its ranges named`() = runBlocking {
        // Prepare
        seed()
        val expected = listOf(
            listOf("2029-12-01" to "2029-12-17", "2030-01-01" to "2030-01-17", "2030-02-01" to "2030-02-17"), listOf("2029-03-01" to "2029-03-17"),
        )

        // Do
        fun JsonObject.range() = text("from") to text("to")
        val clip = MARCH.clip(LocalDate(2030, 3, 17))
        val actual = listOf(
            clip.baseJson(ComparisonBase.AVERAGE_3).getValue("average_of").jsonArray.map { it.jsonObject.range() },
            listOf(clip.baseJson(ComparisonBase.YEAR_AGO).range()),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN averages and thresholds shape the answer EXPECT them named`() = runBlocking {
        // Prepare
        seed()
        val expected = listOf("2030-01" to "2030-02", "500.00 AMD", "500.00 AMD", "2")

        // Do
        val over = report("income_expense").json.getValue("average_over").jsonObject
        val review = report("review").json
        val actual = listOf(
            over.text("from") to over.text("to"), report("compare").json.text("changes_from"), review.text("changes_from"), review.text("average_over_months"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category from a report is archived EXPECT it to open by the id of its row`() = runBlocking {
        // Prepare
        seed()
        harness.seed(alice) { koin ->
            koin.get<CategoryRepository>().update(leisure, CategoryInput(null, "Подписки", CategoryKind.EXPENSE, archived = true, color = null, icon = null))
        }
        val expected = "3000.00 AMD"

        // Do
        val id = report("categories").rows("categories").first { it.text("category") == "Подписки" }.text("id")!!
        val actual = report("categories", "category" to id).json.text("total_amount")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows are sorted by size EXPECT the biggest first`() = runBlocking {
        // Prepare
        seed()
        fun Reply.sizes(list: String, field: String) = rows(list).map { abs(it.text(field)!!.substringBefore(' ').toDouble()) }
        val expected = true to true

        // Do
        val changes = report("compare").sizes("changes", "diff")
        val envelopes = report("pace").sizes("envelopes", "spent")
        val actual = (changes.size > 1 && changes == changes.sortedDescending()) to (envelopes.size > 1 && envelopes == envelopes.sortedDescending())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all rates are known EXPECT no incomplete mark`() = runBlocking {
        // Prepare
        seed()
        val expected = false

        // Do
        val actual = "incomplete" in report("categories").json

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a parameter does not fit the report EXPECT an explanation`() = runBlocking {
        // Prepare
        seed()
        val expected = listOf(
            "Отчёт pace не понимает «category»; у него есть: from, to, base", "Отчёт age_of_money не понимает «from»; параметров у него нет",
            "Темп считается за один месяц: from — первое число, to — последнее или сегодня", "Темп сравнивается только с previous или average_3",
            "Итоги бывают за месяц или за год: from и to — его начало и конец", "Период ещё не начался: сегодня 2030-03-17", "from позже to",
            "Вместе с to нужен from", "limit — от 1 до 50",
            "«Кафе» — подкатегория: возьми категорию верхнего уровня или summarize_operations",
        ).map { Reply(it, true) }

        // Do
        val actual = listOf(
            report("pace", "category" to "Еда"), report("age_of_money", "from" to "2030-01-01"), report("pace", "from" to "2030-01-01"),
            report("pace", "base" to "year_ago"), report("review", "from" to "2030-02-03"), report("top", "from" to "2030-04-01"),
            report("top", "from" to "2030-03-02", "to" to "2030-03-01"), report("top", "to" to "2030-03-01"), report("top", "limit" to "51"),
            report("categories", "category" to "Кафе"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the main currency is not chosen EXPECT an explanation`() = runBlocking {
        // Prepare
        harness.seedAccount(alice)
        val expected = Reply("В приложении не выбрана основная валюта — отчётов пока нет", true)

        // Do
        val actual = report("categories")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are too many rows EXPECT the total first and the smallest rows cut with a mark`() = runBlocking {
        // Prepare
        seed()
        harness.seed(alice) { koin ->
            val payees = koin.get<PayeeRepository>()
            val operations = koin.get<OperationRepository>()
            repeat(400) { index ->
                val payee = payees.create("Получатель с довольно длинным именем номер $index")
                operations.create(OperationInput(LocalDate(2030, 3, 15), OperationDetails.Expense(card, 1_000L + index, leisure, payee), null, emptySet()))
            }
        }
        val expected = listOf(true, true, "true", true, money(phoneBook().payees(MARCH).total))

        // Do
        val reply = report("payees")
        val rows = reply.rows("payees")
        val actual = listOf(
            reply.text.length <= MAX_RESPONSE_CHARS, reply.text.indexOf("\"total_amount\"") < reply.text.indexOf("\"payees\":"), reply.json.text("truncated"),
            rows.size.toString() == reply.json.text("shown") && rows.size < 400, reply.json.text("total_amount"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debts are listed EXPECT each currency apart and the totals at today's rate`() = runBlocking {
        // Prepare
        seed()
        val expected = listOf(
            listOf("5000.00 AMD", "25000.00 AMD"), "Арам",
            listOf(listOf("5000.00 AMD", null, "2030-03-14", "2000.00 AMD"), listOf(null, "50.00 USD", "2030-03-17", null)),
        )

        // Do
        val reply = harness.call(alice, listDebts)
        val person = reply.rows("people").single()
        val actual = listOf(
            reply.json.texts("owed_to_you", "you_owe"), person.text("person"),
            person.getValue("balances").jsonArray.map { it.jsonObject.texts("owes_you", "you_owe", "since", "returned") },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a person was deleted by a device that did not know of the debt EXPECT him listed, and the debts of the capital`() = runBlocking {
        // Prepare
        seed(rates = emptyList())
        val late = principal(alice.familyId)
        val replicas = Replicas(harness.backend, harness.clock)
        var person: PayeeId by Delegates.notNull()
        harness.seed(alice) { person = it.get<PayeeRepository>().create("Гор") }
        replicas.use(late) { phone ->
            phone.refresh()
            harness.seed(alice) { it.get<PayeeRepository>().delete(person) }
            phone.koin.get<OperationRepository>()
                .create(OperationInput(LocalDate(2030, 3, 15), OperationDetails.Debt(card, 900_000, DebtDirection.GIVEN, person), null, emptySet()))
            phone.send()
        }
        replicas.close()
        val expected = setOf("Гор", "Арам") to money(phoneBook().capital(MARCH).composition.debts)

        // Do
        val reply = harness.call(alice, listDebts)
        val actual = reply.rows("people").map { it.text("person") }.toSet() to reply.json.text("owed_to_you")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account was deleted by a device that did not know of its operation EXPECT it listed, and the capital of the app`() = runBlocking {
        // Prepare
        seed()
        val late = principal(alice.familyId)
        val replicas = Replicas(harness.backend, harness.clock)
        var safe: AccountId by Delegates.notNull()
        harness.seed(alice) { safe = it.get<AccountRepository>().create(accountInput("Сейф", 5_000_000)) }
        val before = phoneBook().capital(MARCH).total.amountMinor
        replicas.use(late) { phone ->
            phone.refresh()
            harness.seed(alice) { it.get<AccountRepository>().delete(safe) }
            phone.koin.get<OperationRepository>()
                .create(OperationInput(LocalDate(2030, 3, 15), OperationDetails.Expense(safe, 900_000, food, null), null, emptySet()))
            phone.send()
        }
        replicas.close()
        val expected = money(Money(4_100_000, AMD)) to money(Money(before - 900_000, AMD))

        // Do
        val listed = harness.listAccounts(alice).rows("accounts").single { it.text("name") == "Сейф" }.text("balance")
        val actual = listed to report("capital").json.text("total_amount")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one person is asked EXPECT the history with running balances, newest first`() = runBlocking {
        // Prepare
        seed()
        val expected = listOf(
            listOf("received", "50.00 USD", "-50.00 USD", null), listOf("received", "2000.00 AMD", "5000.00 AMD", "вернул часть"),
            listOf("given", "7000.00 AMD", "7000.00 AMD", null),
        )

        // Do
        val actual = harness.call(alice, listDebts, "person" to "арам").rows("operations").map { it.texts("direction", "amount", "balance_after", "comment") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no rate EXPECT the debts and the rate to say so`() = runBlocking {
        // Prepare
        seed(rates = emptyList())
        val expected = listOf(
            "0.00 AMD", "Итоги неполные: нет курса USD, эти долги в них не вошли. Скажи об этом человеку.",
            Reply("Нет курса USD на 2030-03-17 и раньше: пересчитать нельзя", true),
        )

        // Do
        val debts = harness.call(alice, listDebts)
        val actual = listOf(debts.json.text("you_owe"), debts.json.text("incomplete"), harness.call(alice, getRates, "currency" to "usd"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is converted EXPECT the rate of the date or the last one before it`() = runBlocking {
        // Prepare
        seed()
        val expected = listOf(
            listOf("1 USD = 500 AMD", null, null, "500", "2030-03-15"), listOf("1 USD = 400 AMD", "10.00 USD", "4000.00 AMD", "400", "2030-01-01"),
            listOf("1 AMD = 0.002 USD", "1000.00 AMD", "2.00 USD", "500", "2030-03-15"),
        )

        // Do
        val actual = listOf(
            arrayOf("currency" to "USD"), arrayOf("currency" to "USD", "amount" to "10", "date" to "2030-02-02"),
            arrayOf("currency" to "AMD", "to" to "USD", "amount" to "1000"),
        ).map { args ->
            val json = harness.call(alice, getRates, *args).json
            json.texts("rate", "amount", "result") + json.getValue("rates").jsonArray.single().jsonObject.texts("in_AMD", "date")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN neither currency is the dram EXPECT the exact rate of the pair`() = runBlocking {
        // Prepare
        seed(rates = listOf(rate("2030-03-15", 400), rate("2030-03-15", 5).copy(currency = "RUB")))
        val expected = listOf("1 RUB = 0.0125 USD", "1250.00 USD")

        // Do
        val actual = harness.call(alice, getRates, "currency" to "RUB", "to" to "USD", "amount" to "100000").json.texts("rate", "result")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount does not fit EXPECT an explanation`() = runBlocking {
        // Prepare
        seed()
        val expected = Reply("Сумма слишком большая", true)

        // Do
        val actual = harness.call(alice, getRates, "currency" to "USD", "amount" to "10000000000000000")

        // Check
        assertEquals(expected, actual)
    }
}
