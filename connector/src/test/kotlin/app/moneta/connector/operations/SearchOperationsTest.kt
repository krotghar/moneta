package app.moneta.connector.operations

import app.moneta.connector.Reply
import app.moneta.connector.accountInput
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val EUR = CurrencyCode("EUR")

class SearchOperationsTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    private suspend fun search(vararg args: Pair<String, Any?>): Reply = family.call("search_operations", *args)

    private fun Reply.totalAmount(): JsonObject = json.getValue("total_amount").jsonObject

    private fun expense(amount: Long = 10_000) = OperationDetails.Expense(family.card, amount, null, null)

    /** Данные и ожидания `FeedSearchTest` приложения. */
    @Test
    fun `WHEN a text is searched EXPECT what the feed of the app finds`() = runBlocking {
        // Prepare
        val payee = family.addPayee("Пиццерия")
        val (lunch, taxiRide) = family.onPhone { koin ->
            val accounts = koin.get<AccountRepository>()
            val card = accounts.create(accountInput("Карта Ameria", 0))
            val usdCard = accounts.create(accountInput("Карта USD", 0, USD))
            val trip = koin.get<TagRepository>().create(TagInput("Поездка", archived = false))
            val purchase = OperationDetails.Expense(usdCard, 2_000, family.taxi, null, Money(780_000, EUR), ConversionSource.BANK_NONCASH)
            val operations = koin.get<OperationRepository>()
            listOf(
                OperationInput(TODAY, OperationDetails.Expense(card, 4_130_050, family.cafe, payee), "Обед с коллегами", setOf(trip)),
                OperationInput(TODAY, purchase, null, emptySet()),
            ).map { operations.create(it).value.toString() }
        }
        val expected = mapOf(
            "ПИЦЦ" to setOf(lunch), "коллег" to setOf(lunch), "еда" to setOf(lunch), "поездк" to setOf(lunch), "usd" to setOf(taxiRide),
            "41 300" to setOf(lunch), "7800" to setOf(taxiRide), "4130" to emptySet(), "  " to setOf(lunch, taxiRide),
        )

        // Do
        val actual = expected.mapValues { (query, _) -> search("text" to query).found().toSet() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text has another spelling of the letter EXPECT the operation found`() = runBlocking {
        // Prepare
        val id = family.addOnPhone(expense(), comment = "Зелёный чай")
        val expected = listOf(id)

        // Do
        val actual = search("text" to "зеленый").found()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a filter is given EXPECT only what matches it`() = runBlocking {
        // Prepare
        val friend = family.addPayee("Арам Петросян")
        val tag = family.onPhone { it.get<TagRepository>().create(TagInput("поездка", archived = true)) }
        val food = family.addOnPhone(OperationDetails.Expense(family.card, 10_000, family.food, null), LocalDate(2030, 3, 1))
        val cafe = family.addOnPhone(OperationDetails.Expense(family.cash, 20_000, family.cafe, friend), LocalDate(2030, 3, 2), tagIds = setOf(tag))
        val transfer = family.addOnPhone(OperationDetails.Transfer(family.card, 40_000, family.dollars, 100, null), LocalDate(2030, 3, 3))
        val debt = family.addOnPhone(OperationDetails.Debt(family.card, 50_000, DebtDirection.GIVEN, friend), LocalDate(2030, 3, 4))
        val old = family.addOnPhone(OperationDetails.Expense(family.oldAccount, 70_000, family.oldCategory, null), LocalDate(2030, 3, 5))
        val expected = mapOf(
            mapOf("from" to "2030-03-02", "to" to "2030-03-03") to setOf(cafe, transfer),
            mapOf("account" to "доллар") to setOf(transfer),
            mapOf("account" to "Карта") to setOf(food, transfer, debt),
            mapOf("account" to "Старый счёт") to setOf(old),
            mapOf("category" to "Еда") to setOf(food, cafe),
            mapOf("category" to "Еда / Каф") to setOf(cafe),
            mapOf("category" to "Старая категория") to setOf(old),
            mapOf("payee" to "арам") to setOf(cafe, debt),
            mapOf("tag" to "поездка") to setOf(cafe),
            mapOf("kind" to "transfer") to setOf(transfer),
            mapOf("min_amount" to "200", "max_amount" to "400") to setOf(cafe, transfer),
            mapOf("max_amount" to "1") to setOf(transfer),
            mapOf("min_amount" to "2", "max_amount" to "99") to emptySet(),
            mapOf("payee" to "арам", "kind" to "debt") to setOf(debt),
        )

        // Do
        val actual = expected.mapValues { (filters, _) -> search(*filters.toList().toTypedArray()).found().toSet() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a filter makes no sense EXPECT an explanation`() = runBlocking {
        // Prepare
        val expected = listOf(
            "Начало периода позже конца: 2030-03-02 и 2030-03-01",
            "min_amount больше max_amount",
            "Параметр «min_amount» — число вида 1200 или 1200.50, без пробелов и знака",
            "Параметр «limit» — от 1 до 100",
            "Параметр «offset» не может быть меньше нуля",
            "Нет получателя «Арам».",
        )

        // Do
        val actual = listOf(
            search("from" to "2030-03-02", "to" to "2030-03-01"),
            search("min_amount" to "2", "max_amount" to "1.5"),
            search("min_amount" to "-1"),
            search("limit" to 101),
            search("offset" to -1),
            search("payee" to "Арам"),
        ).map { it.text }

        // Check
        assertEquals(expected, actual)
    }

    /** Листает поиск, пока ответ называет следующую страницу. */
    private suspend fun pages(vararg args: Pair<String, Any?>): List<Reply> = buildList {
        var offset: String? = "0"
        while (offset != null) {
            val page = search(*args, "offset" to offset.toInt())
            add(page)
            offset = page.text("next_offset")
        }
    }

    @Test
    fun `WHEN the result is read by pages EXPECT every operation once, newest first, under the same totals`() = runBlocking {
        // Prepare
        val ids = (1..5).map { day -> family.addOnPhone(expense(day * 100L), LocalDate(2030, 3, day)) }
        family.addOnPhone(OperationDetails.Income(family.card, 700, null, null), LocalDate(2030, 2, 1))
        val total = parse("""{"spent":"15.00 AMD","received":"0.00 AMD"}""")
        val expected = listOf(ids.reversed(), List(3) { "5" to total })

        // Do
        val pages = pages("limit" to 2, "kind" to "expense")
        val actual = listOf(pages.flatMap { it.found() }, pages.map { it.text("found") to it.totalAmount() })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the page does not fit into the answer EXPECT the money total intact and the next page to go on`() = runBlocking {
        // Prepare
        val ids = family.onPhone { koin ->
            List(100) {
                koin.get<OperationRepository>().create(OperationInput(TODAY, expense(100), "а".repeat(290), emptySet())).value.toString()
            }
        }
        val expected = listOf<Any?>("true", "100.00 AMD", ids.toSet(), 100)

        // Do
        val pages = pages("limit" to 100)
        val found = pages.flatMap { it.found() }
        val actual = listOf<Any?>(pages.first().text("truncated"), pages.first().totalAmount().text("spent"), found.toSet(), found.size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several currencies and kinds are found EXPECT the totals of the feed`() = runBlocking {
        // Prepare
        val friend = family.addPayee("Арам")
        family.addOnPhone(expense())
        family.addOnPhone(OperationDetails.Expense(family.dollars, 100, null, null))
        family.addOnPhone(OperationDetails.Expense(family.deposit, 5_000, null, null))
        family.addOnPhone(OperationDetails.Debt(family.card, 1_000, DebtDirection.GIVEN, friend))
        family.addOnPhone(OperationDetails.Debt(family.card, 3_000, DebtDirection.RECEIVED, friend))
        family.addOnPhone(OperationDetails.Transfer(family.card, 90_000, family.cash, 90_000, null))
        val expected = parse("""{"spent":"560.00 AMD","received":"30.00 AMD","approximate":true}""")

        // Do
        val actual = search().totalAmount()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rate is missing EXPECT the total called incomplete`() = runBlocking {
        // Prepare
        family.addOnPhone(expense())
        family.addOnPhone(OperationDetails.Expense(family.dollars, 100, null, null), LocalDate(2030, 3, 1))
        family.addOnPhone(OperationDetails.Income(family.dollars, 100, null, null), LocalDate(2030, 3, 1))
        val expected = listOf(
            parse("""{"spent":"100.00 AMD","approximate":true}"""),
            listOf(parse("""{"currency":"USD","operations":2}""")),
            listOf("Итог неполный: нет курса USD для операций: 2"),
        )

        // Do
        val reply = search()
        val actual = listOf(reply.totalAmount(), reply.list("missing_rates"), reply.notes())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family has no main currency EXPECT a total only while one currency is found`() = runBlocking {
        // Prepare
        val other = TestFamily()
        other.onPhone { koin ->
            val accounts = koin.get<AccountRepository>()
            val operations = koin.get<OperationRepository>()
            listOf(accounts.create(accountInput("Карта", 0)), accounts.create(accountInput("Доллары", 0, USD))).forEach {
                operations.create(OperationInput(TODAY, OperationDetails.Expense(it, 100, null, null), null, emptySet()))
            }
        }
        val expected = listOf(
            parse("""{"spent":"1.00 USD","received":"0.00 USD"}""") to emptyList(),
            null to listOf("Итога нет: в приложении не выбрана основная валюта, а валюты разные"),
        )

        // Do
        val actual = listOf(arrayOf("account" to "Доллары"), emptyArray())
            .map { other.call("search_operations", *it) }.map { it.json["total_amount"] to it.notes() }
        other.close()

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN planned operations match EXPECT them counted and listed apart, nearest first`() = runBlocking {
        // Prepare
        val done = family.expense()
        val later = family.expense("date" to "2030-05-01")
        val sooner = family.expense("date" to "2030-03-18")
        val expected = listOf<Any?>(listOf(done), "2", listOf(sooner, later), listOf("planned", "planned"))

        // Do
        val all = search()
        val planned = search("status" to "planned")
        val actual = listOf<Any?>(all.found(), all.text("planned_found"), planned.found(), planned.list("operations").map { it.text("status") })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted operations are asked for EXPECT the last deleted first and no moved ones`() = runBlocking {
        // Prepare
        val first = family.expense()
        val planned = family.expense("date" to "2030-03-18")
        val moved = family.expense()
        family.update(moved, "date" to "2030-03-19")
        family.delete(first)
        family.clock.millis += 1_000
        family.delete(planned)
        val expected = listOf(planned, first) to listOf("2030-03-17T17:46:41Z", "2030-03-17T17:46:40Z")

        // Do
        val reply = search("status" to "deleted")
        val actual = reply.found() to reply.list("operations").map { it.text("deleted_at") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account of a deleted operation is deleted too EXPECT the operation still shown`() = runBlocking {
        // Prepare
        val id = family.addOnPhone(OperationDetails.Expense(family.cash, 100, null, null))
        family.onPhone { koin ->
            koin.get<OperationRepository>().delete(OperationId(Uuid.parse(id)))
            koin.get<AccountRepository>().delete(family.cash)
        }
        val expected = listOf("1.00 AMD" to "Наличные")

        // Do
        val actual = search("status" to "deleted").list("operations").map { it.text("amount") to it.text("account") }

        // Check
        assertEquals(expected, actual)
    }
}
