package app.moneta.connector.operations

import app.moneta.connector.Reply
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.report.IncomeExpense
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.categories
import app.moneta.core.analytics.report.category
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.analytics.report.payees
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val FEBRUARY = LocalDate(2030, 2, 10)
private val PERIOD = AnalyticsPeriod.Custom(LocalDate(2030, 1, 1), TODAY)
private val DATES = arrayOf<Pair<String, Any?>>("from" to "2030-01-01", "to" to "2030-03-17")

/** Итоги сверяются с отчётами «Аналитики» на телефоне той же семьи. */
class SummarizeOperationsTest {
    private val family = TestFamily()
    private lateinit var tags: List<TagId>

    /** Две валюты, возврат, долги, накопления, метки, счёт вне бюджета, перевод внутри бюджета и операция без курса. */
    @BeforeTest
    fun setUp() = runBlocking {
        family.setUp()
        val shop = family.addPayee("Магазин")
        val friend = family.addPayee("Арам")
        tags = family.onPhone { koin -> listOf("поездка", "дом").map { koin.get<TagRepository>().create(TagInput(it, archived = false)) } }
        val (trip, home) = tags
        family.addOnPhone(OperationDetails.Expense(family.card, 30_000, family.cafe, shop), FEBRUARY, tagIds = setOf(trip, home))
        family.addOnPhone(OperationDetails.Expense(family.card, 10_000, family.food, shop), tagIds = setOf(trip))
        family.addOnPhone(OperationDetails.Expense(family.cash, 25_000, family.taxi, null))
        family.addOnPhone(OperationDetails.Expense(family.dollars, 333, family.taxi, null))
        family.addOnPhone(OperationDetails.Expense(family.card, 1_000, null, null))
        family.addOnPhone(OperationDetails.Income(family.card, 4_000, family.cafe, shop))
        family.addOnPhone(OperationDetails.Income(family.card, 500_000, family.salary, shop), FEBRUARY)
        family.addOnPhone(OperationDetails.Debt(family.card, 7_000, DebtDirection.GIVEN, friend))
        family.addOnPhone(OperationDetails.Debt(family.card, 8_000, DebtDirection.RECEIVED, friend))
        family.addOnPhone(OperationDetails.Transfer(family.card, 60_000, family.deposit, 60_000, family.food))
        family.addOnPhone(OperationDetails.Transfer(family.deposit, 20_000, family.card, 20_000, null))
        family.addOnPhone(OperationDetails.Transfer(family.card, 90_000, family.cash, 90_000, null))
        family.addOnPhone(OperationDetails.Expense(family.deposit, 11_000, null, null))
        family.addOnPhone(OperationDetails.Expense(family.dollars, 100, family.taxi, null), FEBRUARY)
        Unit
    }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    private suspend fun summarize(groupBy: String, vararg args: Pair<String, Any?>): Reply =
        family.call("summarize_operations", "group_by" to groupBy, *args)

    private suspend fun <T> book(block: AnalyticsBook.() -> T): T =
        family.onPhone { (it.get<AnalyticsService>().observeBook().first() as AnalyticsState.Ready).book.block() }

    private fun text(money: Money) = "${money.toDecimalString()} ${money.currency.value}"

    private fun Reply.rows() = list("rows").map { Triple(it.text("id"), it.text("amount"), it.text("operations")) }

    private fun row(id: Any?, amount: Money, operations: Int) = Triple(id?.toString(), text(amount), operations.toString())

    private fun Reply.sumOfRows() = list("rows").sumOf { BigDecimal(it.text("amount")!!.substringBefore(' ')) }

    @Test
    fun `WHEN grouped by category EXPECT the report of the app`() = runBlocking {
        // Prepare
        val expected = book {
            val report = categories(PERIOD)
            text(report.total) to report.rows.filter { it.amount.amountMinor != 0L }
                .map { row(it.categoryId.value.takeIf { _ -> it.categoryId != CategoryId.UNCATEGORIZED }, it.amount, it.operationCount) }
        }

        // Do
        val reply = summarize("category", *DATES)
        val actual = reply.text("total_amount") to reply.rows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one category is chosen EXPECT its subcategories as on its screen`() = runBlocking {
        // Prepare
        val expected = book { category(family.food, PERIOD).subcategories.map { row(it.categoryId.value, it.amount, it.operationCount) } }

        // Do
        val actual = summarize("category", *DATES, "category" to "Еда").rows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN grouped by payee EXPECT the reports of the app for spending and income`() = runBlocking {
        // Prepare
        val expected = book {
            listOf(TopKind.EXPENSES, TopKind.INCOMES).map { kind ->
                val report = payees(PERIOD, kind)
                text(report.total) to report.rows.map { row(it.payeeId?.value, it.amount, it.operationCount) }
            }
        }

        // Do
        val actual = listOf("expense", "income").map { flow ->
            val reply = summarize("payee", *DATES, "flow" to flow)
            reply.text("total_amount") to reply.rows()
        }

        // Check
        assertEquals(expected, actual)
    }

    private fun json(values: IncomeExpense, month: String? = null): JsonObject = parse(
        """{${month?.let { "\"month\":\"$it\"," }.orEmpty()}"expense":"${text(values.expense)}","income":"${text(values.income)}",
        "savings_transfers":"${text(values.savingsTransfers)}"}""",
    )

    @Test
    fun `WHEN grouped by month EXPECT the income and expense report of the app`() = runBlocking {
        // Prepare
        val expected = book {
            val report = incomeExpense(PERIOD)
            json(report.totals) to report.months.filter { it.month.toString() in setOf("2030-02", "2030-03") }
                .map { json(it.values, it.month.toString()) }
        }

        // Do
        val reply = summarize("month", *DATES)
        val actual = reply.json.getValue("total_amount").jsonObject to reply.list("rows")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN grouped by account EXPECT the rows to add up to the spending of the app`() = runBlocking {
        // Prepare
        val total = book { categories(PERIOD).total }
        val expected = listOf(BigDecimal(total.toDecimalString()), text(total), 3)

        // Do
        val reply = summarize("account", *DATES)
        val actual = listOf(reply.sumOfRows(), reply.text("total_amount"), reply.list("rows").size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN grouped by tag EXPECT each row as the app counts the tag and the total once`() = runBlocking {
        // Prepare
        val expected = book {
            Triple(tags.associate { it.value.toString() to text(categories(PERIOD, tagId = it).total) }, text(categories(PERIOD).total), "true")
        }

        // Do
        val reply = summarize("tag", *DATES)
        val rows = reply.rows().filter { it.first != null }.associate { it.first!! to it.second!! }
        val actual = Triple(rows, reply.text("total_amount"), reply.text("rows_overlap"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rate is missing EXPECT the summary called incomplete`() = runBlocking {
        // Prepare
        val expected = listOf(
            Triple("false", parse("""{"currency":"USD","operations":1}"""), listOf("Итог неполный: нет курса USD для операций: 1")),
            Triple("true", null, emptyList()),
        )

        // Do
        val actual = listOf("Такси", "Кафе").map { category ->
            val reply = summarize("category", *DATES, "category" to category)
            Triple(reply.text("complete"), if ("missing_rates" in reply.json) reply.list("missing_rates").single() else null, reply.notes())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN some operations are outside analytics EXPECT their number`() = runBlocking {
        // Prepare
        val expected = "2" to true

        // Do
        val reply = summarize("category", *DATES)
        val actual = reply.text("not_counted") to
            ("2 операции не вошли: переводы между счетами бюджета или счета вне бюджета" in reply.notes())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is moved to savings without category EXPECT it is named and not counted as spending`() = runBlocking {
        // Prepare
        val expected = "0.00 AMD" to listOf("1 операция не вошла: перевод в накопления из «Свободно» — не расход, он виден с group_by=month")
        family.addOnPhone(OperationDetails.Transfer(family.card, 70_000, family.deposit, 70_000, null))

        // Do
        val reply = summarize("category", *DATES, "kind" to "transfer", "min_amount" to "700", "max_amount" to "700")
        val actual = reply.text("total_amount") to reply.notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incomes are asked for and money was moved to savings without category EXPECT it is named`() = runBlocking {
        // Prepare
        val expected = "0.00 AMD" to listOf("1 операция не вошла: перевод в накопления из «Свободно» — не расход, он виден с group_by=month")
        family.addOnPhone(OperationDetails.Transfer(family.card, 70_000, family.deposit, 70_000, null))

        // Do
        val reply = summarize("category", *DATES, "flow" to "income", "kind" to "transfer", "min_amount" to "700", "max_amount" to "700")
        val actual = reply.text("total_amount") to reply.notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only incomes are asked for EXPECT the income flow without savings`() = runBlocking {
        // Prepare
        val expected = "income" to "5000.00 AMD"

        // Do
        val reply = summarize("category", *DATES, "kind" to "income")
        val actual = reply.text("flow") to reply.text("total_amount")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the selection holds the other direction EXPECT its operations named with the way to count them`() = runBlocking {
        // Prepare
        val expected = listOf(
            "70.00 AMD" to listOf("1 операция не вошла: это доходы, их итог — с flow=income"),
            "5000.00 AMD" to listOf("1 операция не вошла: это расходы и возвраты покупок, их итог — с flow=expense"),
            "0.00 AMD" to listOf("1 операция не вошла: возврат из накоплений — не доход и не расход, он виден с group_by=month"),
        )

        // Do
        val actual = listOf(
            summarize("payee", *DATES, "kind" to "debt"),
            summarize("category", *DATES, "kind" to "income"),
            summarize("category", *DATES, "kind" to "transfer", "max_amount" to "200", "min_amount" to "200"),
        ).map { it.text("total_amount") to it.notes() }

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN the number of operations left out changes EXPECT the words to agree`() {
        // Prepare
        val expected = listOf("1 операция не вошла", "3 операции не вошли", "5 операций не вошли", "11 операций не вошли", "21 операция не вошла")

        // Do
        val actual = listOf(1, 3, 5, 11, 21).map(::leftOut)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family has no main currency EXPECT an explanation`() = runBlocking {
        // Prepare
        val other = TestFamily()
        val expected = "В приложении не выбрана основная валюта: итоги посчитать нельзя"

        // Do
        val actual = other.call("summarize_operations", "group_by" to "category").text
        other.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the question cannot be answered EXPECT an explanation`() = runBlocking {
        // Prepare
        val expected = listOf(
            "Счёт «Вклад» вне бюджета, в аналитику он не входит. Итог даст search_operations (total_amount)",
            "С group_by=month параметр «flow» не нужен: в строках и расходы, и доходы",
        )

        // Do
        val actual = listOf(summarize("category", "account" to "Вклад"), summarize("month", "flow" to "income")).map { it.text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rows do not fit into the answer EXPECT the money total intact`() = runBlocking {
        // Prepare
        family.onPhone { koin ->
            repeat(150) { number ->
                val payee = koin.get<PayeeRepository>().create("Получатель $number ".padEnd(290, 'а'))
                val details = OperationDetails.Expense(family.card, 100, null, payee)
                koin.get<OperationRepository>().create(OperationInput(YESTERDAY, details, null, emptySet()))
            }
        }
        val expected = listOf("true", "150", "150.00 AMD")

        // Do
        val reply = summarize("payee", "from" to "2030-03-16", "to" to "2030-03-16")
        val actual = listOf(reply.text("truncated"), reply.text("total"), reply.text("total_amount"))

        // Check
        assertEquals(expected, actual)
    }
}
