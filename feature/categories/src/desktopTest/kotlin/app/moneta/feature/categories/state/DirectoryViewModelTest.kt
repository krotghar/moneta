package app.moneta.feature.categories.state

import androidx.lifecycle.ViewModelStore
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DirectoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@DirectoryViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val koin = application.koin
    private val categories = koin.get<CategoryRepository>()
    private val tags = koin.get<TagRepository>()
    private val payees = koin.get<PayeeRepository>()
    private val history = UndoHistory()
    private val today = TodaySource { flowOf(LocalDate(2026, 12, 24)) }
    private val edits = DirectoryEdits(categories, tags, payees, history)
    private val screen = ViewModelStore()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))

    @AfterTest
    fun tearDown() {
        screen.clear()
        application.close()
        Dispatchers.resetMain()
    }

    private fun directory() = DirectoryViewModel(categories, koin.get(), tags, koin.get(), koin.get(), today, edits).also { screen.put("directory", it) }

    private fun table() = PayeeTableViewModel(payees, koin.get(), koin.get(), categories, flowOf(null), today, edits).also { screen.put("payees", it) }

    @Test
    fun `WHEN the screen is closed while a tag is deleted EXPECT the tag deleted and the way back kept`() = runTest(dispatcher) {
        // Prepare
        val tag = tags.create(TagInput("дача", false))
        val expected = emptyList<String>() to true

        // Do
        directory().deleteTag(tag)
        screen.clear()
        runCurrent()
        val actual = tags.observeTags(includeArchived = true).first().map { it.name } to (history.notice.value?.canUndo ?: false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the screen is closed while payees are merged EXPECT them merged and the way back kept`() = runTest(dispatcher) {
        // Prepare
        val ids: List<PayeeId> = listOf("SAS", "Сас").map { payees.create(it) }
        val expected = listOf("SAS") to true

        // Do
        table().merge(listOf(ids[1]), ids[0])
        screen.clear()
        runCurrent()
        val actual = payees.observePayees().first().map { it.name } to (history.notice.value?.canUndo ?: false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category cannot be deleted EXPECT the caller told so with the reason`() = runTest(dispatcher) {
        // Prepare
        val group: CategoryId = categories.create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, false, null, null))
        categories.create(CategoryInput(group, "Кафе", CategoryKind.EXPENSE, false, null, null))
        val ends = mutableListOf<Boolean>()
        val model = directory()

        // Do
        model.deleteCategory(group, ends::add)
        runCurrent()
        val message = model.messages.first()

        // Check
        assertEquals(listOf(false), ends)
        assertEquals(true, message.isNotBlank())
    }
}
