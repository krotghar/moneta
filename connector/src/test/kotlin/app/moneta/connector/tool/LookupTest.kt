package app.moneta.connector.tool

import app.moneta.connector.TestClock
import app.moneta.connector.accountInput
import app.moneta.connector.replica.InMemoryDatabasePlatform
import app.moneta.connector.replica.replicaGraph
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LookupTest {
    private val graph = replicaGraph(InMemoryDatabasePlatform(), TestClock(), RequestIdGenerator())
    private val accounts: AccountRepository = graph.koin.get()
    private val categories: CategoryRepository = graph.koin.get()
    private val payees: PayeeRepository = graph.koin.get()
    private val tags: TagRepository = graph.koin.get()
    private val goals: SavingsGoalRepository = graph.koin.get()
    private val lookup = Lookup(accounts, categories, payees, tags, goals)
    private val ids = mutableMapOf<String, String>()

    private suspend fun category(name: String, parent: CategoryId? = null): CategoryId = categories.create(
        CategoryInput(parent, name, CategoryKind.EXPENSE, archived = false, color = null, icon = null),
    )

    @BeforeTest
    fun setUp() = runBlocking {
        listOf("Карта Ёлки", "Карта запасная", "Наличные").forEach { ids[it] = accounts.create(accountInput(it, 0)).value.toString() }
        accounts.create(accountInput("Старый счёт", 0, archived = true))
        val food = category("Еда")
        ids["Кафе"] = category("Кафе", food).value.toString()
        category("Кофейни", food)
        payees.create("Пекарня у дома")
        Unit
    }

    @AfterTest
    fun tearDown() = graph.close()

    private fun <T> describe(match: Match<T>, name: (T) -> String): String = try {
        val found = match.orFail()
        name(found) + if ((match as Match.Found).exact) " (точно)" else " (частично)"
    } catch (e: ToolError) {
        e.message.orEmpty()
    }

    private suspend fun account(text: String) = describe(lookup.account(text)) { it.name }

    @Test
    fun `WHEN an account is searched EXPECT id, exact and partial names found ignoring case and yo`() = runBlocking {
        // Prepare
        val expected = listOf("Наличные (точно)", "Карта Ёлки (точно)", "Карта Ёлки (частично)")

        // Do
        val actual = listOf(account(ids.getValue("Наличные")), account("  карта   елки "), account("ёлк"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several accounts match EXPECT all of them listed with ids`() = runBlocking {
        // Prepare
        val expected = "Подходит несколько счетов: «Карта запасная» (${ids["Карта запасная"]}), «Карта Ёлки» (${ids["Карта Ёлки"]})"

        // Do
        val actual = account("карта")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no account matches EXPECT the existing ones listed and an archived one only by its full name`() = runBlocking {
        // Prepare
        val rest = " Есть: «Карта запасная», «Карта Ёлки», «Наличные»"
        val expected = listOf("Нет счёта «вклад».$rest", "Нет счёта «старый».$rest", "Счёт «Старый счёт» в архиве")

        // Do
        val actual = listOf(account("вклад"), account("старый"), account("старый счет"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category is searched with its parent EXPECT the subcategory found`() = runBlocking {
        // Prepare
        val expected = listOf("Кафе (точно)", "Кофейни (частично)", "Еда (точно)")

        // Do
        val actual = listOf("еда/кафе", "Еда / коф", "еда").map { text -> describe(lookup.category(text)) { it.name } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a part of a payee name matches EXPECT it found as not exact`() = runBlocking {
        // Prepare
        val expected = "Пекарня у дома (частично)"

        // Do
        val actual = describe(lookup.payee("пекарня")) { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a tag or a goal is searched EXPECT it found and a closed goal reported`() = runBlocking {
        // Prepare
        tags.create(TagInput("Отпуск", archived = false))
        val savings = accounts.create(accountInput("Копилка", 0).copy(inBudget = false))
        goals.create(savings, SavingsGoalInput("Велосипед", 1_000, null))
        goals.setClosed(goals.create(savings, SavingsGoalInput("Диван", 1_000, null)), true)
        val expected = listOf("Отпуск (частично)", "Велосипед (точно)", "Цель «Диван» закрыта")

        // Do
        val actual = listOf(
            describe(lookup.tag("отп")) { it.name },
            describe(lookup.goal("велосипед")) { it.name },
            describe(lookup.goal("диван")) { it.name },
        )

        // Check
        assertEquals(expected, actual)
    }
}
