package app.moneta.connector.recurring

import app.moneta.core.model.recurring.isOneTime
import app.moneta.connector.DELETED_BEFORE_NOTE
import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.SAVED_BEFORE_NOTE
import app.moneta.connector.accountInput
import app.moneta.connector.principal
import app.moneta.connector.reply
import app.moneta.connector.tool.ConnectorTool
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.properties.Delegates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val TODAY = LocalDate(2030, 3, 17)
private val USD = CurrencyCode("USD")

private val list = recurringTools.first { it.definition.name == "list_recurring" }
private val create = recurringTools.first { it.definition.name == "create_recurring" }
private val update = recurringTools.first { it.definition.name == "update_recurring" }
private val disable = recurringTools.first { it.definition.name == "disable_recurring" }

class RecurringToolsTest {
    private val harness = Harness()
    private val alice = principal()

    private var card: AccountId by Delegates.notNull()
    private var dollars: AccountId by Delegates.notNull()
    private var deposit: AccountId by Delegates.notNull()
    private var rent: CategoryId by Delegates.notNull()
    private var landlord: PayeeId by Delegates.notNull()

    private suspend fun seedRecords() = harness.seed(alice) { koin ->
        val accounts = koin.get<AccountRepository>()
        card = accounts.create(accountInput("Карта", 1_000_000))
        dollars = accounts.create(accountInput("Доллары", 100_000, USD))
        deposit = accounts.create(accountInput("Вклад", 0).copy(inBudget = false))
        val categories = koin.get<CategoryRepository>()
        rent = categories.create(CategoryInput(null, "Аренда", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
        categories.create(CategoryInput(null, "Зарплата", CategoryKind.INCOME, archived = false, color = null, icon = null))
        landlord = koin.get<PayeeRepository>().create("Арам")
    }

    private suspend fun seedRule(rule: RecurrenceRule, posted: List<LocalDate> = emptyList(), details: OperationDetails? = null): String {
        var id: RecurringOperationId? = null
        harness.seed(alice) { koin ->
            val rules = koin.get<RecurringOperationRepository>()
            val expense = details ?: OperationDetails.Expense(card, 100_000, rent, landlord)
            val created = rules.create(RecurringOperationInput(expense, "квартира", rule))
            id = created
            posted.forEach { rules.post(created, it, OperationInput(it, expense, null, emptySet())) }
        }
        return id!!.value.toString()
    }

    private suspend fun call(tool: ConnectorTool, vararg args: Pair<String, Any?>, on: Harness = harness): Reply {
        val json = args.associate { (name, value) ->
            name to when (value) {
                null -> JsonNull
                is Int -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                is List<*> -> buildJsonArray { value.forEach { add(it as String) } }
                else -> JsonPrimitive(value as String)
            }
        }
        val id = if (tool.writes && "request_id" !in json) mapOf("request_id" to JsonPrimitive("request-0001")) else emptyMap()
        return on.runner.call(alice, tool, JsonObject(json + id)).reply()
    }

    /** Правила глазами второго устройства, после обычного синка. */
    private suspend fun onPhone(): List<RecurringOperation> {
        lateinit var rules: List<RecurringOperation>
        harness.seed(alice) { rules = it.get<RecurringOperationRepository>().observeRecurringOperations().first() }
        return rules
    }

    private suspend fun nextOnPhone(): LocalDate? {
        var next: LocalDate? = null
        harness.seed(alice) { koin ->
            val rules = koin.get<RecurringOperationRepository>()
            next = RecurringPlan.nextDue(rules.observeRecurringOperations().first().let { all -> all.singleOrNull() ?: all.single { !it.isOneTime } }, rules.observeHandled().first(), TODAY)
        }
        return next
    }

    private fun Reply.rule(name: String): JsonObject = json.getValue(name).jsonObject
    private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content
    private fun JsonObject.dates(name: String): List<String> = get(name)?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

    private fun rentArgs(vararg more: Pair<String, Any?>): Array<Pair<String, Any?>> = arrayOf(
        "kind" to "expense", "account" to "карта", "amount" to "1000", "category" to "Аренда", "payee" to "арам",
        "unit" to "month", "start_date" to "2030-03-20", *more,
    )

    @Test
    fun `WHEN a rule is created EXPECT it on the phone and the next dates in the answer`() = runBlocking {
        // Prepare
        seedRecords()
        val input = RecurringOperationInput(
            OperationDetails.Expense(card, 100_000, rent, landlord), "за квартиру", RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1),
        )
        val expected = listOf(listOf(input), listOf("2030-03-20", "2030-04-20", "2030-05-20"), "1000.00 AMD", "Арам", "active")

        // Do
        val rule = call(create, *rentArgs("comment" to "за квартиру")).rule("recurring")
        val actual = listOf(onPhone().map { it.toInput() }, rule.dates("next_dates"), rule.text("amount"), rule.text("payee"), rule.text("status"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule is detailed EXPECT weekdays, month day, step and count kept`() = runBlocking {
        // Prepare
        seedRecords()
        val start = LocalDate(2030, 3, 20)
        val expected = setOf(
            RecurrenceRule(start, null, PeriodUnit.WEEK, 2, weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)),
            RecurrenceRule(start, null, PeriodUnit.MONTH, 1, monthDay = 31, count = 12),
            RecurrenceRule(start, LocalDate(2030, 12, 31), PeriodUnit.DAY, 30),
        )

        // Do
        call(create, *rentArgs("unit" to "week", "step" to 2, "weekdays" to listOf("mon", "thu"), "request_id" to "request-0002"))
        call(create, *rentArgs("month_day" to 31, "count" to 12, "request_id" to "request-0003"))
        call(create, *rentArgs("unit" to "day", "step" to 30, "end_date" to "2030-12-31", "request_id" to "request-0004"))
        val actual = onPhone().map { it.rule }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer is lost and the server restarts EXPECT the repeat to keep one rule and one payee`() = runBlocking {
        // Prepare
        seedRecords()
        harness.backend.afterPush = { error("connection lost") }
        val args = rentArgs("payee" to "Новый хозяин")
        val expected = listOf(true, false, "true", 1, 2)

        // Do
        val lost = call(create, *args)
        harness.backend.afterPush = {}
        val repeat = call(create, *args, on = Harness(harness.clock, harness.backend))
        val payees = harness.backend.records(alice.familyId, EntityType.PAYEE).size
        val actual = listOf(lost.isError, repeat.isError, repeat.json.text("repeated"), onPhone().size, payees)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the created rule is deleted on the phone EXPECT the repeat not to bring it back`() = runBlocking {
        // Prepare
        seedRecords()
        call(create, *rentArgs())
        harness.seed(alice) { koin ->
            val rules = koin.get<RecurringOperationRepository>()
            rules.delete(rules.observeRecurringOperations().first().single().id)
        }
        val expected = listOf("true", "true", listOf(DELETED_BEFORE_NOTE), 0)

        // Do
        val repeat = call(create, *rentArgs(), on = Harness(harness.clock, harness.backend))
        val actual = listOf(repeat.json.text("deleted"), repeat.json.text("repeated"), repeat.json.dates("notes"), onPhone().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule starts in the past EXPECT the past dates awaiting and no operations or tags`() = runBlocking {
        // Prepare
        seedRecords()
        val expected = listOf(listOf("2030-01-20", "2030-02-20"), "2030-01-20", listOf("2030-03-20", "2030-04-20", "2030-05-20"), 0, 0)

        // Do
        val rule = call(create, *rentArgs("start_date" to "2030-01-20")).rule("recurring")
        val tags = harness.backend.records(alice.familyId, EntityType.TAG).size
        val actual = listOf(rule.dates("awaiting"), rule.text("next_date"), rule.dates("next_dates"), harness.operationCount(alice), tags)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the parameters contradict EXPECT an explanation and nothing saved, not even the payee`() = runBlocking {
        // Prepare
        seedRecords()
        val cases = listOf(
            rentArgs("payee" to "Кто-то", "end_date" to "2030-01-01") to "Окончание 2030-01-01 раньше начала 2030-03-20",
            rentArgs("payee" to "Кто-то", "end_date" to "2031-01-01", "count" to 3) to "Окончание — либо end_date, либо count",
            rentArgs("payee" to "Кто-то", "count" to 1) to "Один раз — это не регулярный платёж: запиши операцию с будущей датой",
            rentArgs("payee" to "Кто-то", "weekdays" to listOf("mon")) to "weekdays — только для unit=week",
            rentArgs("payee" to "Кто-то", "category" to "Зарплата") to "«Зарплата» — категория доходов",
            rentArgs("payee" to "Кто-то", "to_account" to "Вклад") to "Параметр «to_account» — только для перевода",
            arrayOf<Pair<String, Any?>>(
                "kind" to "transfer", "account" to "Карта", "to_account" to "Доллары", "amount" to "1000", "unit" to "month", "start_date" to "2030-03-20",
            ) to "Счета в разных валютах: задай amount в AMD и to_amount в USD",
            arrayOf<Pair<String, Any?>>(
                "kind" to "transfer", "account" to "Карта", "to_account" to "Доллары", "amount" to "1000", "to_amount" to "3", "category" to "Аренда",
                "unit" to "month", "start_date" to "2030-03-20",
            ) to "Здесь категории не бывает: она есть у перевода из бюджета на счёт вне бюджета и у выданного с бюджетного счёта долга",
        )
        val expected = cases.map { Reply(it.second, true) } + listOf(0, 1)

        // Do
        val replies = cases.mapIndexed { index, (args, _) -> call(create, *args, "request_id" to "request-100$index") }
        val actual = replies + listOf(onPhone().size, harness.backend.records(alice.familyId, EntityType.PAYEE).size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfers and debts repeat EXPECT their own details saved`() = runBlocking {
        // Prepare
        seedRecords()
        val monthly = arrayOf<Pair<String, Any?>>("unit" to "month", "start_date" to "2030-03-20", "account" to "Карта")
        val expected = setOf(
            OperationDetails.Transfer(card, 40_000, dollars, 100, null),
            OperationDetails.Transfer(card, 50_000, deposit, 50_000, rent),
            OperationDetails.Debt(card, 7_000, DebtDirection.GIVEN, landlord, rent),
        )

        // Do
        call(create, *monthly, "kind" to "transfer", "to_account" to "Доллары", "amount" to "400", "to_amount" to "1", "request_id" to "request-0002")
        call(create, *monthly, "kind" to "transfer", "to_account" to "Вклад", "amount" to "500", "category" to "Аренда", "request_id" to "request-0003")
        call(create, *monthly, "kind" to "debt", "debt_direction" to "given", "payee" to "Арам", "amount" to "70", "category" to "Аренда", "request_id" to "request-0004")
        val actual = onPhone().map { it.details }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the amount changes EXPECT the rest kept and both states in the answer`() = runBlocking {
        // Prepare
        seedRecords()
        val rule = RecurrenceRule(LocalDate(2030, 3, 20), LocalDate(2031, 1, 1), PeriodUnit.MONTH, 1, monthDay = 20)
        val id = seedRule(rule)
        val changed = RecurringOperationInput(OperationDetails.Expense(card, 120_050, rent, landlord), "квартира", rule)
        val expected = listOf(listOf(changed), "1000.00 AMD", "1200.50 AMD")

        // Do
        val reply = call(update, "id" to id, "amount" to "1200.50")
        val actual = listOf(onPhone().map { it.toInput() }, reply.rule("before").text("amount"), reply.rule("after").text("amount"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fields are cleared with null EXPECT them empty and the rule endless`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), LocalDate(2031, 1, 1), PeriodUnit.MONTH, 1))
        val expected = listOf(
            RecurringOperationInput(OperationDetails.Expense(card, 100_000, null, null), null, RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1)),
        )

        // Do
        call(update, "id" to id, "category" to null, "payee" to null, "comment" to "", "end_date" to null)
        val actual = onPhone().map { it.toInput() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule of a rule with posted dates changes EXPECT it to count from tomorrow`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 1, 10), null, PeriodUnit.MONTH, 1, monthDay = 10), posted = listOf(LocalDate(2030, 1, 10)))
        val expected = listOf(LocalDate(2030, 3, 18), LocalDate(2030, 4, 5), listOf("2030-02-10", "2030-03-10"), emptyList<String>(), "2030-04-05")

        // Do
        val reply = call(update, "id" to id, "month_day" to 5)
        val after = reply.rule("after")
        val actual = listOf(
            onPhone().single { it.id.value.toString() == id }.trackFrom, nextOnPhone(), reply.rule("before").dates("awaiting"), after.dates("awaiting"), after.text("next_date"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the start of a payment that has not begun moves to today EXPECT it awaited today`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1))
        val expected = listOf("2030-03-17")

        // Do
        val actual = call(update, "id" to id, "start_date" to "2030-03-17").rule("after").dates("awaiting")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the start moves EXPECT the day taken from the old start to follow it`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1, monthDay = 20))
        val expected = listOf("2030-03-25", "2030-04-25", "2030-05-25")

        // Do
        val actual = call(update, "id" to id, "start_date" to "2030-03-25").rule("after").dates("next_dates")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the unit changes without a step EXPECT the old step dropped`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.DAY, 30))
        val expected = RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1)

        // Do
        call(update, "id" to id, "unit" to "month")
        val actual = onPhone().single().rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the new account has another currency EXPECT the amount asked for again`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1))
        val expected = listOf(Reply("Новый счёт в другой валюте: задай amount в USD", true), 100_000L)

        // Do
        val reply = call(update, "id" to id, "account" to "Доллары")
        val actual = listOf(reply, (onPhone().single().details as OperationDetails.Expense).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one side of a currency transfer changes EXPECT the other side asked for`() = runBlocking {
        // Prepare
        seedRecords()
        val rule = RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1)
        val id = seedRule(rule, details = OperationDetails.Transfer(card, 40_000, dollars, 100, null))
        val expected = Reply("Счета в разных валютах: задай amount в AMD и to_amount в USD", true)

        // Do
        val actual = call(update, "id" to id, "amount" to "800")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing or an unknown rule is given EXPECT an explanation`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1))
        val expected = listOf(
            Reply("Не задано, что изменить", true),
            Reply("Нет регулярного платежа с таким id; список — list_recurring с include_ended=true", true),
            Reply("id — из ответа list_recurring", true),
        )

        // Do
        val actual = listOf(
            call(update, "id" to id),
            call(update, "id" to landlord.value.toString(), "amount" to "5", "request_id" to "request-0002"),
            call(disable, "id" to "Аренда"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rule is disabled EXPECT no dates from today on and the overdue ones still awaiting`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 2, 17), null, PeriodUnit.MONTH, 1, count = 12), posted = emptyList())
        val expected = listOf(
            RecurrenceRule(LocalDate(2030, 2, 17), LocalDate(2030, 3, 16), PeriodUnit.MONTH, 1),
            listOf("2030-02-17", "2030-03-17"), listOf("2030-02-17"), emptyList<String>(),
        )

        // Do
        val reply = call(disable, "id" to id)
        val actual = listOf(
            onPhone().single().rule, reply.rule("before").dates("awaiting"), reply.rule("after").dates("awaiting"), reply.rule("after").dates("next_dates"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rule that has not begun is disabled EXPECT nothing awaited on the phone`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1))
        val expected = listOf<Any?>("ended", null)

        // Do
        val reply = call(disable, "id" to id)
        val actual = listOf(reply.rule("after").text("status"), nextOnPhone())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the end is given EXPECT it, and a later one than the rule has refused`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1))
        val expected = listOf(
            LocalDate(2030, 5, 31), Reply("Платёж и так заканчивается 2030-05-20; оставшиеся даты ждут «Провести» в приложении", true), LocalDate(2030, 5, 31),
        )

        // Do
        call(disable, "id" to id, "end_date" to "2030-05-31")
        val end = onPhone().single().rule.endDate
        val later = call(disable, "id" to id, "end_date" to "2030-08-31", "request_id" to "request-0002")
        val actual = listOf(end, later, onPhone().single().rule.endDate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation is moved and cancelled EXPECT its date changed and then skipped`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(OneTimePlan.rule(LocalDate(2030, 3, 25)))
        val expected = listOf(LocalDate(2030, 3, 28), null, true)

        // Do
        call(update, "id" to id, "start_date" to "2030-03-28")
        val moved = nextOnPhone()
        call(disable, "id" to id)
        val refused = call(update, "id" to id, "unit" to "month", "request_id" to "request-0002").isError
        val actual = listOf(moved, nextOnPhone(), refused)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules are listed EXPECT the nearest first and the ended ones on request`() = runBlocking {
        // Prepare
        seedRecords()
        val later = seedRule(RecurrenceRule(LocalDate(2030, 4, 1), null, PeriodUnit.YEAR, 1))
        val overdue = seedRule(RecurrenceRule(LocalDate(2030, 1, 10), null, PeriodUnit.MONTH, 1), posted = listOf(LocalDate(2030, 1, 10)))
        val planned = seedRule(OneTimePlan.rule(LocalDate(2030, 3, 25)))
        val ended = seedRule(RecurrenceRule(LocalDate(2030, 1, 5), LocalDate(2030, 1, 6), PeriodUnit.MONTH, 1), posted = listOf(LocalDate(2030, 1, 5)))
        seedRule(OneTimePlan.rule(LocalDate(2030, 2, 1)), posted = listOf(LocalDate(2030, 2, 1)))
        val live = listOf(overdue to "2030-02-10", planned to "2030-03-25", later to "2030-04-01")
        val expected = listOf(live, live + (ended to "null"), "2", listOf("2030-02-10", "2030-03-10"))

        // Do
        fun Reply.rows() = (json.getValue("recurring") as JsonArray).map { it.jsonObject }
        val active = call(list)
        val all = call(list, "include_ended" to true)
        val actual = listOf(
            active.rows().map { it.text("id") to it.text("next_date") }, all.rows().map { it.text("id") to it.text("next_date") },
            active.json.text("awaiting_total"), active.rows().first().dates("awaiting"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a disabled rule is brought back EXPECT the first date and the count as before`() = runBlocking {
        // Prepare
        seedRecords()
        val rule = RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1, count = 12)
        val id = seedRule(rule)
        val expected = listOf(rule, null, LocalDate(2030, 3, 20))

        // Do
        call(disable, "id" to id)
        call(update, "id" to id, "count" to 12, "request_id" to "request-0002")
        val restored = onPhone().single()
        val actual = listOf(restored.rule, restored.trackFrom, nextOnPhone())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the end is cleared EXPECT the count gone too`() = runBlocking {
        // Prepare
        seedRecords()
        val rule = RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1, count = 12)
        val id = seedRule(rule)
        val expected = rule.copy(count = null)

        // Do
        call(update, "id" to id, "end_date" to null)
        val actual = onPhone().single().rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation is already posted EXPECT it not to wait again`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(OneTimePlan.rule(LocalDate(2030, 3, 10)), posted = listOf(LocalDate(2030, 3, 10)))
        val expected = listOf(
            Reply("Эта запланированная операция уже проведена или отменена. Проведённую меняет update_operation, отменённую верни через restore_operation", true), null,
        )

        // Do
        val actual = listOf(call(update, "id" to id, "start_date" to "2030-04-05"), nextOnPhone())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two payees share the name EXPECT a refusal and no third one`() = runBlocking {
        // Prepare
        seedRecords()
        harness.seed(alice) { it.get<PayeeRepository>().create("Арам") }
        val expected = listOf(true, true, 2)

        // Do
        val reply = call(create, *rentArgs())
        val payees = harness.backend.records(alice.familyId, EntityType.PAYEE).size
        val actual = listOf(reply.isError, reply.text.startsWith("«арам» подходит не целиком или не к одной записи"), payees)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule changes EXPECT the awaited dates named as kept`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 1, 10), null, PeriodUnit.MONTH, 1), posted = listOf(LocalDate(2030, 1, 10)))
        val expected = listOf("2030-02-10", "2030-03-10")

        // Do
        val actual = call(update, "id" to id, "month_day" to 5).json.dates("kept_awaiting")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule and the amount change EXPECT the awaited payment kept with its amount as a planned operation`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 10), null, PeriodUnit.MONTH, 1))
        val before = onPhone().single().toInput()
        val expected = listOf(OneTimePlan.input(OperationInput(LocalDate(2030, 3, 10), before.details, before.comment, emptySet())))

        // Do
        call(update, "id" to id, "month_day" to 5, "amount" to 500)
        val actual = onPhone().filter { it.isOneTime }.map { it.toInput() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the start is absurdly old EXPECT a refusal`() = runBlocking {
        // Prepare
        seedRecords()
        val expected = Reply("start_date — не раньше 2000-01-01", true)

        // Do
        val actual = call(create, *rentArgs("start_date" to "0203-03-20"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer changes EXPECT both amounts kept and the category gone with the account that allowed it`() = runBlocking {
        // Prepare
        seedRecords()
        val rule = RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1)
        val currency = seedRule(rule, details = OperationDetails.Transfer(card, 40_000, dollars, 100, null))
        val savings = seedRule(rule, details = OperationDetails.Transfer(card, 50_000, deposit, 50_000, rent))
        val expected = setOf(OperationDetails.Transfer(card, 40_000, dollars, 100, null), OperationDetails.Transfer(card, 50_000, dollars, 200, null))

        // Do
        call(update, "id" to currency, "comment" to "обмен")
        call(update, "id" to savings, "to_account" to "Доллары", "to_amount" to "2", "request_id" to "request-0002")
        val actual = onPhone().map { it.details }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a part of a name is given EXPECT the options with ids and nothing saved`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1))
        val before = onPhone()
        fun refusal(query: String, name: String, id: Any, hint: String = "") = Reply(
            "«$query» подходит не целиком или не к одной записи: «$name» ($id). Если ясно, что имел в виду человек, повтори с id.$hint", true,
        )
        val newPayee = " Если это другой, новый получатель — с new_payee=true."
        val refusals = listOf(
            refusal("Арен", "Аренда", rent.value), refusal("Кар", "Карта", card.value), refusal("Ара", "Арам", landlord.value, newPayee),
        )
        val expected = listOf(refusals, refusals, before, 1)

        // Do
        val parts = listOf("category" to "Арен", "account" to "Кар", "payee" to "Ара")
        val created = parts.mapIndexed { index, part -> call(create, *rentArgs(part), "request_id" to "request-100$index") }
        val updated = parts.mapIndexed { index, part -> call(update, "id" to id, part, "request_id" to "request-200$index") }
        val actual = listOf(created, updated, onPhone(), harness.backend.records(alice.familyId, EntityType.PAYEE).size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the similar payee is not the one meant EXPECT the flag to create a new one`() = runBlocking {
        // Prepare
        seedRecords()
        val expected = listOf("Ара", "true", 2)

        // Do
        val reply = call(create, *rentArgs("payee" to "Ара", "new_payee" to true))
        val payees = harness.backend.records(alice.familyId, EntityType.PAYEE).size
        val actual = listOf(reply.rule("recurring").text("payee"), reply.json.text("new_payee"), payees)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a later date was skipped before disabling EXPECT the first date back after enabling`() = runBlocking {
        // Prepare
        seedRecords()
        val id = seedRule(RecurrenceRule(LocalDate(2030, 3, 20), null, PeriodUnit.MONTH, 1))
        harness.seed(alice) { koin ->
            val rules = koin.get<RecurringOperationRepository>()
            rules.skip(rules.observeRecurringOperations().first().single().id, LocalDate(2030, 4, 20))
        }
        val expected = LocalDate(2030, 3, 20)

        // Do
        call(disable, "id" to id)
        call(update, "id" to id, "end_date" to null, "request_id" to "request-0002")
        val actual = nextOnPhone()

        // Check
        assertEquals(expected, actual)
    }

    /** Разовое правило ждёт 20-го, а его прежняя дата, 18-е, проведена живой операцией. */
    private suspend fun movedAfterPosting(): String {
        val id = seedRule(OneTimePlan.rule(LocalDate(2030, 3, 18)), posted = listOf(LocalDate(2030, 3, 18)))
        harness.seed(alice) { koin ->
            val rules = koin.get<RecurringOperationRepository>()
            val rule = rules.observeRecurringOperations().first().single()
            rules.update(rule.id, rule.toInput().copy(rule = OneTimePlan.rule(LocalDate(2030, 3, 20))))
        }
        return id
    }

    @Test
    fun `WHEN a planned operation moves to a day already posted or cancelled EXPECT a refusal and it still waits`() = runBlocking {
        // Prepare
        seedRecords()
        val id = movedAfterPosting()
        harness.seed(alice) { it.get<RecurringOperationRepository>().skip(RecurringOperationId(Uuid.parse(id)), LocalDate(2030, 3, 21)) }
        val expected = listOf(true to "На 2030-03-18 этот платёж уже проведён", true to "На 2030-03-21 этот платёж уже отменён", LocalDate(2030, 3, 20), 1)

        // Do
        val replies = listOf("2030-03-18", "2030-03-21").mapIndexed { index, date ->
            call(update, "id" to id, "start_date" to date, "payee" to "Новый", "request_id" to "request-000$index")
        }
        val payees = harness.backend.records(alice.familyId, EntityType.PAYEE).size
        val actual = replies.map { it.isError to it.text.substringBefore(" операцией").substringBefore(":") } + listOf(nextOnPhone(), payees)

        // Check
        assertEquals<List<Any?>>(expected, actual)
    }

    @Test
    fun `WHEN a planned operation with a posted day moves to today EXPECT it to wait today`() = runBlocking {
        // Prepare
        seedRecords()
        val id = movedAfterPosting()
        val expected = false to TODAY

        // Do
        val reply = call(update, "id" to id, "start_date" to TODAY.toString())
        val actual = reply.isError to nextOnPhone()

        // Check
        assertEquals<Pair<Boolean, LocalDate?>>(expected, actual)
    }

    @Test
    fun `WHEN another rule comes with a used request after a restart EXPECT the old one and a word that nothing is created`() = runBlocking {
        // Prepare
        seedRecords()
        call(create, *rentArgs())
        val restarted = Harness(harness.clock, harness.backend)
        val expected = listOf(null, "1000.00 AMD", listOf(SAVED_BEFORE_NOTE), 1, 1)

        // Do
        val reply = call(create, *rentArgs("amount" to "2000", "payee" to "Новый"), on = restarted)
        restarted.replicas.close()
        val payees = harness.backend.records(alice.familyId, EntityType.PAYEE).size
        val actual = listOf(
            reply.text.takeIf { reply.isError }, reply.json["recurring"]?.jsonObject?.text("amount"), reply.json.dates("notes"), onPhone().size, payees,
        )

        // Check
        assertEquals<List<Any?>>(expected, actual)
    }
}
