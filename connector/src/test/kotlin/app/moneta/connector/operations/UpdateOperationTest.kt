package app.moneta.connector.operations

import app.moneta.connector.accountInput
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

class UpdateOperationTest {
    private val family = TestFamily()
    private lateinit var trip: Pair<String, TagId>
    private lateinit var shop: Pair<String, PayeeId>

    @BeforeTest
    fun setUp() = runBlocking {
        family.setUp()
        trip = "поездка" to family.onPhone { it.get<TagRepository>().create(TagInput("поездка", archived = false)) }
        shop = "Магазин" to family.addPayee("Магазин")
    }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    private fun full(amount: Long = 10_000) =
        OperationDetails.Expense(family.card, amount, family.cafe, shop.second, Money(100, USD), ConversionSource.IMPORT)

    /** Операция человека со всеми полями. */
    private suspend fun human(details: OperationDetails = full()): String =
        family.addOnPhone(details, YESTERDAY, "Обед", setOf(trip.second))

    private suspend fun input(id: String): OperationInput? =
        family.operation(id)?.let { OperationInput(it.date, it.details, it.comment, it.tagIds) }

    @Test
    fun `WHEN one field is named EXPECT the others untouched`() = runBlocking {
        // Prepare
        val id = human()
        val expected = OperationInput(YESTERDAY, full(), "Ужин", setOf(trip.second)) to
            parse("""{"comment":{"was":"Обед","now":"Ужин"}}""")

        // Do
        val reply = family.update(id, "comment" to "Ужин")
        val actual = input(id) to reply.changed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the payee is cleared EXPECT the comment and the rest untouched`() = runBlocking {
        // Prepare
        val id = human()
        val details = OperationDetails.Expense(family.card, 10_000, family.cafe, null, Money(100, USD), ConversionSource.IMPORT)
        val expected = OperationInput(YESTERDAY, details, "Обед", setOf(trip.second)) to setOf("payee")

        // Do
        val reply = family.update(id, "payee" to null)
        val actual = input(id) to reply.changed().keys

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fields are cleared EXPECT them empty and named in the answer`() = runBlocking {
        // Prepare
        val id = human()
        val expected = OperationInput(YESTERDAY, OperationDetails.Expense(family.card, 10_000, null, null), null, emptySet()) to
            setOf("category", "payee", "comment", "tags", "original")

        // Do
        val reply = family.update(
            id, "category" to null, "payee" to "", "comment" to null, "tags" to emptyList<String>(), "original_amount" to null,
        )
        val actual = input(id) to reply.changed().keys

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a required field is cleared or nothing is named EXPECT an error and nothing sent`() = runBlocking {
        // Prepare
        val id = human()
        val expected = listOf(
            "Поле «amount» нельзя очистить", "Поле «date» нельзя очистить", "Не названо ни одного поля для изменения",
        ) to family.serverState()

        // Do
        val replies = listOf(family.update(id, "amount" to null), family.update(id, "date" to ""), family.update(id))
        val actual = replies.map { it.text } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same values are given EXPECT nothing sent`() = runBlocking {
        // Prepare
        val id = human()
        val expected = listOf(parse("{}"), listOf("Уже так, изменений нет"), family.serverState())

        // Do
        val reply = family.update(id, "amount" to "100.00", "category" to "Кафе", "payee" to "магазин", "tags" to listOf("Поездка"))
        val actual = listOf(reply.changed(), reply.notes(), family.serverState())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN names are given in part EXPECT the options with ids and nothing sent`() = runBlocking {
        // Prepare
        val id = human()
        val (goalId, saving) = family.onPhone { koin ->
            koin.get<SavingsGoalRepository>().create(family.deposit, SavingsGoalInput("Ремонт кухни", 1_000, null)) to
                koin.get<OperationRepository>()
                    .create(OperationInput(TODAY, OperationDetails.Income(family.deposit, 100, null, null), null, emptySet()))
        }
        fun refusal(what: String, name: String, id: Uuid) = "$what нет. Похожие: «$name» ($id). "
        val repeat = "Повтори вызов с id подходящего"
        val expected = listOf(
            refusal("Счёта «налич»", "Наличные", family.cash.value) + repeat,
            refusal("Категории «такс»", "Такси", family.taxi.value) + repeat,
            refusal("Получателя «мага»", "Магазин", shop.second.value) + "Передай id подходящего или new_payee=true, чтобы завести нового",
            refusal("Метки «поезд»", "поездка", trip.second.value) + "Передай id подходящего или new_tags=true, чтобы завести новую",
            refusal("Цели «ремонт»", "Ремонт кухни", goalId.value) + repeat,
        ) to family.serverState()

        // Do
        val replies = listOf(
            family.update(id, "account" to "налич"),
            family.update(id, "category" to "такс"),
            family.update(id, "payee" to "мага"),
            family.update(id, "tags" to listOf("поезд")),
            family.update(saving.value.toString(), "goal" to "ремонт"),
        )
        val actual = replies.map { it.text } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the refused edit is repeated with the ids EXPECT it applied`() = runBlocking {
        // Prepare
        val id = human()
        val expected: OperationDetails = full().copy(accountId = family.cash, categoryId = family.taxi)

        // Do
        family.update(id, "account" to family.cash.value, "category" to family.taxi.value)
        val actual = family.operation(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kind changes EXPECT the category dropped and the rest converted`() = runBlocking {
        // Prepare
        val id = human()
        val expected = listOf(
            OperationDetails.Income(family.card, 10_000, null, shop.second, Money(100, USD), ConversionSource.IMPORT),
            OperationDetails.Transfer(family.card, 10_000, family.cash, 10_000, null),
        )

        // Do
        val actual = listOf(arrayOf("kind" to "income"), arrayOf("kind" to "transfer", "to_account" to "Наличные")).map {
            family.update(id, *it)
            family.operation(id)?.details
        }

        // Check
        assertEquals<List<OperationDetails?>>(expected, actual)
    }

    @Test
    fun `WHEN a debt is turned into another kind EXPECT refusal`() = runBlocking {
        // Prepare
        val message = "Долг нельзя превратить в другую операцию и наоборот: удали её и создай новую"
        val debt = human(OperationDetails.Debt(family.card, 100, DebtDirection.GIVEN, shop.second))
        val expense = human()
        val expected = listOf(message, message, "Поле «payee» нельзя очистить")

        // Do
        val actual = listOf(
            family.update(debt, "kind" to "expense"), family.update(expense, "kind" to "debt"), family.update(debt, "payee" to null),
        ).map { it.text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the direction of a debt changes EXPECT its category dropped`() = runBlocking {
        // Prepare
        val id = human(OperationDetails.Debt(family.card, 100, DebtDirection.GIVEN, shop.second, family.food))
        val expected: OperationDetails = OperationDetails.Debt(family.card, 100, DebtDirection.RECEIVED, shop.second)

        // Do
        family.update(id, "debt_direction" to "received")
        val actual = family.operation(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the new account has another currency EXPECT the amount asked for and then taken`() = runBlocking {
        // Prepare
        val id = human()
        val expected = listOf<Any?>(
            "Валюта счёта меняется с AMD на USD: передай amount в USD", OperationDetails.Expense(family.dollars, 300, family.cafe, shop.second),
        )

        // Do
        val refused = family.update(id, "account" to "Доллары")
        family.update(id, "account" to "Доллары", "amount" to "3")
        val actual = listOf(refused.text, family.operation(id)?.details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sides of a transfer change EXPECT their amounts to follow the currencies`() = runBlocking {
        // Prepare
        val id = human(OperationDetails.Transfer(family.card, 40_000, family.cash, 40_000, null))
        val expected = listOf(
            false to OperationDetails.Transfer(family.card, 50_000, family.cash, 50_000, null),
            true to OperationDetails.Transfer(family.card, 50_000, family.cash, 50_000, null),
            false to OperationDetails.Transfer(family.card, 50_000, family.dollars, 125, null),
            true to OperationDetails.Transfer(family.card, 50_000, family.dollars, 125, null),
            false to OperationDetails.Transfer(family.card, 60_000, family.dollars, 125, null),
            false to OperationDetails.Transfer(family.card, 60_000, family.dollars, 150, null),
            false to OperationDetails.Transfer(family.card, 60_000, family.deposit, 60_000, null),
        )

        // Do
        val actual = listOf(
            arrayOf("amount" to "500"), arrayOf("to_account" to "Доллары"), arrayOf("to_account" to "Доллары", "to_amount" to "1.25"),
            arrayOf("amount" to "600"), arrayOf("amount" to "600", "to_amount" to "1.25"), arrayOf("to_amount" to "1.5"),
            arrayOf("to_account" to "Вклад"),
        ).map { args -> family.update(id, *args).isError to family.operation(id)?.details }

        // Check
        assertEquals<List<Pair<Boolean, OperationDetails?>>>(expected, actual)
    }

    @Test
    fun `WHEN only the sent amount of a transfer between currencies changes EXPECT the received one asked for`() = runBlocking {
        // Prepare
        val id = human(OperationDetails.Transfer(family.dollars, 10_000, family.card, 4_000_000, null))
        val message = "Счета в разных валютах: передай и to_amount (сейчас 40000.00 AMD). Не изменилось — передай прежнее"
        val expected = message to family.serverState()

        // Do
        val actual = family.update(id, "amount" to "200").text to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount of a foreign purchase changes EXPECT the original kept and the source manual`() = runBlocking {
        // Prepare
        val id = human()
        val expected: OperationDetails = full(amount = 41_000).copy(conversionSource = ConversionSource.MANUAL)

        // Do
        family.update(id, "amount" to "410")
        val actual = family.operation(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the original amount changes alone EXPECT the charged amount estimated again`() = runBlocking {
        // Prepare
        val id = human()
        val expected = full(amount = 80_000).copy(original = Money(200, USD), conversionSource = ConversionSource.CBA) to "true"

        // Do
        val reply = family.update(id, "original_amount" to "2")
        val actual = family.operation(id)?.details to reply.text("amount_estimated")

        // Check
        assertEquals<Pair<OperationDetails?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the new account is in the currency of the purchase EXPECT the original dropped`() = runBlocking {
        // Prepare
        val id = human()
        val expected: OperationDetails = OperationDetails.Expense(family.dollars, 100, family.cafe, shop.second)

        // Do
        family.update(id, "account" to "Доллары", "amount" to "1")
        val actual = family.operation(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a reconciled operation changes its amount EXPECT the lost mark named`() = runBlocking {
        // Prepare
        val id = human()
        family.onPhone { it.get<OperationRepository>().markReconciled(setOf(OperationId(Uuid.parse(id)))) }
        val expected = listOf(emptyList(), listOf("Отметка «сверено» снята"))

        // Do
        val actual = listOf(family.update(id, "comment" to "Ужин"), family.update(id, "amount" to "1")).map { it.notes() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the tags are replaced EXPECT the whole new list with ai kept`() = runBlocking {
        // Prepare
        val id = family.expense("tags" to listOf("поездка"))
        val expected = parse("""{"tags":{"was":["ai","поездка"],"now":["ai","дом"]}}""")

        // Do
        val actual = family.update(id, "tags" to listOf("дом")).changed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ai is asked for on a human operation EXPECT refusal`() = runBlocking {
        // Prepare
        family.expense()
        val id = human()
        val expected = "Метку «ai» ставит только создание операции через помощника"

        // Do
        val actual = family.update(id, "tags" to listOf("ai", "поездка")).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account of the operation is archived EXPECT the other fields still editable`() = runBlocking {
        // Prepare
        val old = family.onPhone { it.get<AccountRepository>().create(accountInput("Закрытый", 0, archived = true)) }
        val id = human(OperationDetails.Expense(old, 100, family.oldCategory, null))
        val expected: OperationDetails = OperationDetails.Expense(old, 200, family.oldCategory, null)

        // Do
        family.update(id, "amount" to "2", "account" to old.value, "category" to family.oldCategory.value)
        val actual = family.operation(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date moves to the future EXPECT a rule with the same id and the losses named`() = runBlocking {
        // Prepare
        val id = human()
        val plain = OperationInput(TOMORROW, OperationDetails.Expense(family.card, 10_000, family.cafe, shop.second), "Обед", emptySet())
        val expected = listOf(
            id, "planned", listOf(plannedNote(TOMORROW), "Потеряны: метки «поездка»; исходная сумма 1.00 USD"),
            listOf(OneTimePlan.input(plain)), 0,
        )

        // Do
        val reply = family.update(id, "date" to "2030-03-18")
        val actual = listOf(reply.id, reply.text("status"), reply.notes(), family.rules().map { it.toInput() }, family.operations().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edit into the future repeats after a restart EXPECT nothing changed twice`() = runBlocking {
        // Prepare
        val id = human()
        family.update(id, "date" to "2030-03-18")
        family.restart()
        val expected = listOf<Any>(listOf("Уже так, изменений нет"), 1, 0)

        // Do
        val reply = family.update(id, "date" to "2030-03-18")
        val actual = listOf<Any>(reply.notes(), family.rules().size, family.operations().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation posted from a rule moves to the future EXPECT it to stay an operation`() = runBlocking {
        // Prepare
        val planned = family.expense("date" to "2030-03-18")
        val id = family.update(planned, "date" to "2030-03-17").id
        val expected = listOf<Any?>("planned", listOf("До этой даты операция не входит в остатки"), TOMORROW)

        // Do
        val reply = family.update(id, "date" to "2030-03-18")
        val actual = listOf<Any?>(reply.text("status"), reply.notes(), family.operation(id)?.date)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation is edited EXPECT the rule updated`() = runBlocking {
        // Prepare
        val id = family.expense("date" to "2030-03-18")
        val later = OperationInput(TOMORROW, OperationDetails.Expense(family.card, 20_000, null, null), null, emptySet())
        val expected = listOf(OneTimePlan.input(later)) to "У запланированной операции нет меток, цели и исходной суммы"

        // Do
        family.update(id, "amount" to "200")
        val refused = family.update(id, "tags" to listOf("поездка")).text
        val actual = family.rules().map { it.toInput() } to refused

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an overdue planned operation is edited without a date EXPECT it still waiting under its id`() = runBlocking {
        // Prepare
        val id = family.expense("date" to "2030-03-18")
        family.clock.millis += 3 * DAY_MILLIS
        val input = OperationInput(TOMORROW, OperationDetails.Expense(family.card, 10_000, null, null), "Обед", emptySet())
        val expected = listOf(id, "planned", listOf(OneTimePlan.input(input)), 0)

        // Do
        val reply = family.update(id, "comment" to "Обед")
        val actual = listOf(reply.id, reply.text("status"), family.rules().map { it.toInput() }, family.operationRecords())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date of an overdue planned operation is named EXPECT it posted on that date`() = runBlocking {
        // Prepare
        val id = family.expense("date" to "2030-03-18")
        family.clock.millis += 3 * DAY_MILLIS
        val expected = listOf<Any?>(id, "done", listOf(TOMORROW))

        // Do
        val reply = family.update(id, "date" to "2030-03-18")
        val actual = listOf<Any?>(reply.text("previous_id"), reply.text("status"), family.operations().map { it.date })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation is told to have no goal EXPECT no error`() = runBlocking {
        // Prepare
        val id = family.expense("date" to "2030-03-18")
        val expected = false to "200.00 AMD"

        // Do
        val reply = family.update(id, "amount" to "200", "goal" to "none")
        val actual = reply.isError to reply.text("amount")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation moves to today EXPECT it posted once under a new id`() = runBlocking {
        // Prepare
        val planned = family.expense("date" to "2030-03-18")
        val reply = family.update(planned, "date" to "2030-03-17", "tags" to listOf("поездка"))
        family.restart()
        val expected = listOf<Any?>(
            planned, "done", listOf(setOf(trip.second)), "Запланированная операция уже проведена: её id — ${reply.id}", 1,
        )

        // Do
        val repeated = family.update(planned, "date" to "2030-03-17", "tags" to listOf("поездка"))
        val actual = listOf<Any?>(
            reply.text("previous_id"), reply.text("status"), family.operations().map { it.tagIds }, repeated.text, family.operationRecords(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the id is not an editable operation EXPECT what to do instead`() = runBlocking {
        // Prepare
        val deleted = family.expense()
        family.delete(deleted)
        val monthly = family.onPhone { koin ->
            val once = OneTimePlan.input(OperationInput(TOMORROW, full().copy(original = null, conversionSource = null), null, emptySet()))
            koin.get<RecurringOperationRepository>().create(once.copy(rule = once.rule.copy(count = null)))
        }
        val removed = family.expense("date" to "2030-03-18")
        family.onPhone { koin ->
            val recurring = koin.get<RecurringOperationRepository>()
            recurring.delete(recurring.observeRecurringOperations().first().single { it.id.value.toString() == removed }.id)
        }
        val expected = listOf(
            "id операции — UUID из ответа add_operation или search_operations",
            "Операции с таким id нет. Найди её через search_operations",
            "Операция удалена. Сначала верни её через restore_operation",
            "Это регулярный платёж, а не операция: используй update_recurring или disable_recurring",
            "Запланированная операция удалена в приложении, вернуть её нельзя; создай новую через add_operation",
        )

        // Do
        val actual = listOf("кофе", Uuid.random().toString(), deleted, monthly.value.toString(), removed)
            .map { family.update(it, "amount" to "1").text }

        // Check
        assertEquals(expected, actual)
    }
}
