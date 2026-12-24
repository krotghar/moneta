package app.moneta.connector.goals

import app.moneta.connector.AMD
import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.SAVED_BEFORE_NOTE
import app.moneta.connector.START_DATE
import app.moneta.connector.principal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.content

private fun JsonObject.change(key: String): Pair<String?, String?> =
    getValue(key).jsonObject.let { it.text("before") to it.text("after") }

private fun Reply.goals(): List<JsonObject> = json.getValue("goals").jsonArray.map { it.jsonObject }

private fun Reply.goal(name: String): JsonObject = goals().single { it.text("name") == name }

/** На «Копилке» 1000.00 AMD: цели «Отпуск» и «Ремонт», закрытая «Старая»; на «Сейфе» — «Машина». */
class GoalToolsTest {
    private val harness = Harness()
    private val backend = harness.backend
    private val alice = principal()
    private val ids = mutableMapOf<String, String>()

    @BeforeTest
    fun setUp() = runBlocking {
        harness.seed(alice) { koin ->
            val accounts = koin.get<AccountRepository>()
            val goals = koin.get<SavingsGoalRepository>()
            suspend fun account(name: String) = accounts.create(
                AccountInput(name, AccountType.CASH, AMD, false, false, 100_000, START_DATE, null),
            )
            val box = account("Копилка")
            val safe = account("Сейф")
            listOf("Отпуск" to box, "Ремонт" to box, "Старая" to box, "Машина" to safe).forEach { (name, accountId) ->
                ids[name] = goals.create(accountId, SavingsGoalInput(name, 40_000, null)).value.toString()
            }
            goals.setClosed(app.moneta.core.model.account.goal.SavingsGoalId(kotlin.uuid.Uuid.parse(ids.getValue("Старая"))), true)
        }
    }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    private fun tool(name: String) = goalTools.single { it.definition.name == name }

    private suspend fun fund(goal: String, amount: String, requestId: String = UUID.randomUUID().toString(), on: Harness = harness) =
        on.call(alice, tool("fund_goal"), "goal" to goal, "amount" to amount, "request_id" to requestId)

    private suspend fun move(
        from: String,
        to: String,
        amount: String,
        requestId: String = UUID.randomUUID().toString(),
        on: Harness = harness,
    ) = on.call(alice, tool("move_between_goals"), "from" to from, "to" to to, "amount" to amount, "request_id" to requestId)

    private suspend fun saved(): Map<String?, String?> =
        harness.call(alice, tool("list_goals")).goals().associate { it.text("name") to it.text("saved") }

    private fun moves() = backend.records(alice.familyId, EntityType.GOAL_MOVE).size

    @Test
    fun `WHEN goals are listed EXPECT the progress and the unassigned money of the account`() = runBlocking {
        // Prepare
        fund("Отпуск", "100")
        val expected = listOf("Отпуск", "Копилка", "100.00 AMD", "400.00 AMD", "25", "false", "900.00 AMD")

        // Do
        val goal = harness.call(alice, tool("list_goals"), "account" to "Копилка").goal("Отпуск")
        val actual = listOf("name", "account", "saved", "target", "percent", "reached", "account_unassigned").map { goal.text(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a goal is funded EXPECT it and the unassigned money before and after`() = runBlocking {
        // Prepare
        val expected = listOf("0.00 AMD" to "100.00 AMD", "1000.00 AMD" to "900.00 AMD")

        // Do
        val reply = fund("Отпуск", "100")
        val actual = listOf(reply.goal("Отпуск").change("saved"), reply.json.change("account_unassigned"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money goes to another goal and back to unassigned EXPECT both goals to follow`() = runBlocking {
        // Prepare
        fund("Отпуск", "100")
        val expected = mapOf<String?, String?>(
            "Отпуск" to "40.00 AMD", "Ремонт" to "50.00 AMD", "Машина" to "0.00 AMD",
        )

        // Do
        move("Отпуск", "Ремонт", "60")
        move("Ремонт", "unassigned", "10")
        val actual = saved()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a goal operation breaks a rule EXPECT its refusal and nothing written`() = runBlocking {
        // Prepare
        fund("Отпуск", "100")
        val before = moves()
        val calls: List<Pair<String, suspend () -> Reply>> = listOf(
            "Не разложено только 900.00 AMD" to { fund("Отпуск", "900.01") },
            "Цель «Старая» закрыта" to { fund(ids.getValue("Старая"), "1") },
            "Сумма должна быть больше нуля" to { fund("Отпуск", "0") },
            "В «Отпуск» только 100.00 AMD" to { move("Отпуск", "Ремонт", "100.01") },
            "В «Ремонт» только 0.00 AMD" to { move("Ремонт", "unassigned", "1") },
            "Перекладывать можно только между целями одного счёта" to { move("Отпуск", "Машина", "1") },
            "Откуда и куда должны различаться" to { move("Отпуск", "Отпуск", "1") },
            "Цель «Старая» закрыта" to { move("Отпуск", ids.getValue("Старая"), "1") },
        )
        val expected = calls.map { Reply(it.first, true) } to before

        // Do
        val actual = calls.map { it.second() } to moves()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a goal is named in part EXPECT the write refused with the match offered`() = runBlocking {
        // Prepare
        val refusal = Reply("Ничего не записано: точного имени «Отп» нет. Подходит: «Отпуск» (${ids.getValue("Отпуск")})", true)
        val expected = listOf<Any>(refusal, refusal, refusal, 0)

        // Do
        val actual = listOf<Any>(fund("Отп", "1"), move("Отп", "Ремонт", "1"), move("Ремонт", "Отп", "1"), moves())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goals are listed by a part of the account name EXPECT them found`() = runBlocking {
        // Prepare
        val expected = listOf("Машина")

        // Do
        val actual = harness.call(alice, tool("list_goals"), "account" to "Сей").goals().map { it.text("name") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN closed goals are asked for EXPECT them listed as closed`() = runBlocking {
        // Prepare
        val expected = listOf("Старая" to "true")

        // Do
        val actual = harness.call(alice, tool("list_goals"), "include_closed" to "true").goals()
            .filter { it.text("closed") != null }
            .map { it.text("name") to it.text("closed") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a goal has a date EXPECT the monthly need rounded as in the app`() = runBlocking {
        // Prepare
        val date = LocalDate(2030, 7, 17)
        harness.seed(alice) { koin ->
            val accounts = koin.get<AccountRepository>()
            val goals = koin.get<SavingsGoalRepository>()
            val box = accounts.observeAccounts().first().single { it.name == "Копилка" }.id
            val dollars = accounts.create(
                AccountInput("Доллары", AccountType.CASH, CurrencyCode("USD"), false, false, 0, START_DATE, null),
            )
            goals.create(box, SavingsGoalInput("Ноутбук", 5_000_000, date))
            goals.create(dollars, SavingsGoalInput("Камера", 100_100, date))
        }
        val expected = listOf("13000.00 AMD", "260.00 USD")

        // Do
        val reply = harness.call(alice, tool("list_goals"))
        val actual = listOf("Ноутбук", "Камера").map { reply.goal(it).text("monthly_need") }

        // Check
        assertEquals(expected, actual)
    }

    /** Счёт без операций удаляется вместе с живой целью «Машина». */
    private suspend fun deleteSafe() = harness.seed(alice) { koin ->
        val accounts = koin.get<AccountRepository>()
        accounts.delete(accounts.observeAccounts().first().single { it.name == "Сейф" }.id)
    }

    @Test
    fun `WHEN the account of a goal is deleted EXPECT the goal neither listed nor written`() = runBlocking {
        // Prepare
        deleteSafe()
        val refusal = Reply("Счёт этой цели удалён: с ней ничего сделать нельзя", true)
        val expected = listOf<Any>(listOf("Отпуск", "Ремонт"), refusal, 0)

        // Do
        val listed = harness.call(alice, tool("list_goals")).goals().map { it.text("name") }
        val actual = listOf<Any>(listed, fund(ids.getValue("Машина"), "1"), moves())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a goal of a deleted account has the same name EXPECT the living one funded`() = runBlocking {
        // Prepare
        harness.seed(alice) { koin ->
            val box = koin.get<AccountRepository>().observeAccounts().first().single { it.name == "Копилка" }.id
            koin.get<SavingsGoalRepository>().create(box, SavingsGoalInput("Машина", 40_000, null))
        }
        deleteSafe()
        val expected = "Копилка"

        // Do
        val actual = fund("Машина", "1").json.text("account")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account is deleted before a repeat after a restart EXPECT a clear refusal`() = runBlocking {
        // Prepare
        fund("Машина", "1", requestId = "request-0001")
        deleteSafe()
        val restarted = Harness(harness.clock, backend)
        val expected = Reply("Счёт этой цели удалён: с ней ничего сделать нельзя", true)

        // Do
        val actual = fund("Машина", "1", requestId = "request-0001", on = restarted)
        restarted.replicas.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN funding is repeated with the same request_id EXPECT one move`() = runBlocking {
        // Prepare
        fund("Отпуск", "100", requestId = "request-0001")
        val expected = 1

        // Do
        fund("Отпуск", "100", requestId = "request-0001")
        val actual = moves()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to funding is lost and the server restarts EXPECT the current figures and one move`() = runBlocking {
        // Prepare
        backend.afterPush = { error("lost") }
        fund("Отпуск", "600", requestId = "request-0001")
        backend.afterPush = {}
        val restarted = Harness(harness.clock, backend)
        val expected = listOf<Any?>("true", "600.00 AMD", "600.00 AMD", "400.00 AMD", 1)

        // Do
        val reply = fund("Отпуск", "600", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val actual = listOf<Any?>(
            reply.json.text("repeated"), reply.json.text("amount"), reply.goal("Отпуск").text("saved"),
            reply.json.text("account_unassigned"), moves(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to a move is lost and the server restarts EXPECT both goals and one pair of moves`() = runBlocking {
        // Prepare
        harness.clock.millis += 1_000
        fund("Отпуск", "100")
        harness.clock.millis += 1_000
        backend.afterPush = { error("lost") }
        move("Отпуск", "Ремонт", "100", requestId = "request-0001")
        backend.afterPush = {}
        val restarted = Harness(harness.clock, backend)
        val expected = listOf<Any?>("true", "100.00 AMD", "0.00 AMD", "100.00 AMD", 3)

        // Do
        val reply = move("Отпуск", "Ремонт", "100", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val actual = listOf<Any?>(
            reply.json.text("repeated"), reply.json.text("amount"), reply.goal("Отпуск").text("saved"),
            reply.goal("Ремонт").text("saved"), moves(),
        )

        // Check
        assertEquals(expected, actual)
    }

    private fun Reply.notes(): List<String> = json["notes"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

    @Test
    fun `WHEN another funding comes with a used request after a restart EXPECT the old one and a word that nothing is created`() = runBlocking {
        // Prepare
        fund("Отпуск", "100", requestId = "request-0001")
        val restarted = Harness(harness.clock, backend)
        val expected = listOf("100.00 AMD", listOf("Отпуск"), listOf(SAVED_BEFORE_NOTE), 1)

        // Do
        val reply = fund("Ремонт", "200", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val actual = listOf(reply.json.text("amount"), reply.goals().map { it.text("name") }, reply.notes(), moves())

        // Check
        assertEquals<List<Any?>>(expected, actual)
    }

    @Test
    fun `WHEN another move comes with a used request after a restart EXPECT the old one and a word that nothing is created`() = runBlocking {
        // Prepare
        fund("Отпуск", "500")
        move("Отпуск", "Ремонт", "100", requestId = "request-0001")
        val restarted = Harness(harness.clock, backend)
        val expected = listOf("100.00 AMD", listOf("Отпуск", "Ремонт"), listOf(SAVED_BEFORE_NOTE), 3)

        // Do
        val reply = move("Отпуск", "unassigned", "50", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val actual = listOf(reply.json.text("amount"), reply.goals().map { it.text("name") }, reply.notes(), moves())

        // Check
        assertEquals<List<Any?>>(expected, actual)
    }
}
