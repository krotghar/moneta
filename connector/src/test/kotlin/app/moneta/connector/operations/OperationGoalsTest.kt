package app.moneta.connector.operations

import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private const val GOAL_CHANGED = "Накопленное в цели «Отпуск» изменилось"
private val INCOME = arrayOf<Pair<String, Any?>>("kind" to "income", "account" to "Вклад", "amount" to "10")

class OperationGoalsTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    /** Цель на вкладе или на новом счёте [account] вне бюджета. */
    private suspend fun goal(name: String, account: String? = null): SavingsGoalId = family.onPhone { koin ->
        val accountId = if (account == null) family.deposit else koin.get<AccountRepository>().create(family.offBudget(account))
        koin.get<SavingsGoalRepository>().create(accountId, SavingsGoalInput(name, 1_000_000, null))
    }

    /** Id цели каждой живой связи с операцией. */
    private suspend fun links(): List<SavingsGoalId> =
        family.onPhone { it.get<SavingsGoalRepository>().observeMoves().first() }.map { it.goalId }

    private suspend fun saved(): Long = family.onPhone { koin ->
        val operations = koin.get<OperationRepository>().observeOperations().first().associateBy { it.id }
        GoalLedger.savedOf(koin.get<SavingsGoalRepository>().observeMoves().first(), family.deposit, operations)
    }

    @Test
    fun `WHEN the account has one open goal EXPECT the operation linked to it`() = runBlocking {
        // Prepare
        val trip = goal("Отпуск")
        val expected = "Отпуск" to listOf(trip)

        // Do
        val actual = family.add(*INCOME).text("goal") to links()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account has several goals EXPECT none chosen and a note`() = runBlocking {
        // Prepare
        goal("Отпуск")
        goal("Ремонт")
        val note = "На счёте «Вклад» несколько целей: «Отпуск», «Ремонт». Операция не отнесена ни к одной; " +
            "если нужно, передай goal через update_operation"
        val expected = listOf(note, "Бюджет не меняется") to emptyList<SavingsGoalId>()

        // Do
        val actual = family.add(*INCOME).notes() to links()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a goal is named or refused EXPECT exactly that`() = runBlocking {
        // Prepare
        goal("Отпуск")
        val repair = goal("Ремонт")
        val expected = listOf("Ремонт", null) to listOf(repair)

        // Do
        val named = family.add(*INCOME, "goal" to "ремонт")
        val refused = family.add(*INCOME, "goal" to "none")
        val actual = listOf(named.text("goal"), refused.text("goal")) to links()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the goal does not belong to the operation EXPECT an error and nothing sent`() = runBlocking {
        // Prepare
        goal("Отпуск")
        goal("Машина", account = "Накопления")
        val expected = listOf(
            "Цель «Машина» не относится к счёту «Вклад»", "У счетов этой операции нет открытых целей",
        ) to family.serverState()

        // Do
        val replies = listOf(
            family.add(*INCOME, "goal" to "Машина"),
            family.add("kind" to "expense", "account" to "Карта", "amount" to "1", "goal" to "Отпуск"),
        )
        val actual = replies.map { it.text } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is transferred EXPECT the goal of the receiver first and of the source otherwise`() = runBlocking {
        // Prepare
        goal("Отпуск")
        goal("Машина", account = "Накопления")
        val expected = listOf("Машина", "Отпуск", "Отпуск")

        // Do
        val actual = listOf("Вклад" to "Накопления", "Карта" to "Вклад", "Вклад" to "Карта").map { (from, to) ->
            family.add("kind" to "transfer", "account" to from, "to_account" to to, "amount" to "1").text("goal")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is edited, deleted and restored EXPECT the goal to follow`() = runBlocking {
        // Prepare
        goal("Отпуск")
        val expected = listOf(1_000L, 3_000L, 0L, 3_000L)

        // Do
        val id = family.add(*INCOME).id
        val actual = listOf(saved()) + listOf(suspend { family.update(id, "amount" to "30") }, { family.delete(id) }, { family.restore(id) })
            .map { step ->
                step()
                saved()
            }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation of a goal is deleted and restored EXPECT each answer to say the goal changed`() = runBlocking {
        // Prepare
        goal("Отпуск")
        val id = family.add(*INCOME).id
        val expected = listOf(listOf(GOAL_CHANGED, "Бюджет не меняется"), listOf(GOAL_CHANGED, "Бюджет не меняется"))

        // Do
        val actual = listOf(family.delete(id), family.restore(id)).map { it.notes() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation is posted by an edit EXPECT it linked to the only goal`() = runBlocking {
        // Prepare
        val trip = goal("Отпуск")
        val planned = family.add(*INCOME, "date" to "2030-03-18").id
        val expected = "Отпуск" to listOf(trip)

        // Do
        val actual = family.update(planned, "date" to "2030-03-17").text("goal") to links()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation leaves the account of the goal EXPECT a note and the link kept`() = runBlocking {
        // Prepare
        val trip = goal("Отпуск")
        val id = family.add(*INCOME).id
        val expected = listOf("Операция больше не меняет цель «Отпуск»") to listOf(trip)

        // Do
        val reply = family.update(id, "account" to "Карта", "category" to "Зарплата")
        val actual = reply.notes() to links()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the goal is changed and then cleared EXPECT the link to follow`() = runBlocking {
        // Prepare
        goal("Отпуск")
        val repair = goal("Ремонт")
        val id = family.add(*INCOME, "goal" to "Отпуск").id
        val expected = listOf(listOf(repair), emptyList())

        // Do
        val actual = listOf("Ремонт", null).map { goal ->
            family.update(id, "goal" to goal)
            links()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone unlinks the goal before the repeat EXPECT it to stay unlinked`() = runBlocking {
        // Prepare
        goal("Отпуск")
        val request = "request_id" to "request-0001"
        val id = family.add(*INCOME, request).id
        family.onPhone { it.get<SavingsGoalRepository>().link(OperationId(Uuid.parse(id)), TODAY, null) }
        family.restart()
        val expected = "true" to emptyList<SavingsGoalId>()

        // Do
        val actual = family.add(*INCOME, request).text("repeated") to links()

        // Check
        assertEquals(expected, actual)
    }
}
