package app.moneta.feature.operations.picker.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.PayeePickerArgs
import app.moneta.feature.operations.picker.PayeePickerViewModel
import app.moneta.feature.operations.picker.TagPickerViewModel
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class PickerModuleTest {

    @Test
    fun `WHEN picker module loaded with database EXPECT all picker view models resolve`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), pickerModule) }
        val koin = application.koin
        val expected = 3

        // Do
        val resolved = listOf(
            koin.get<CategoryAllViewModel> { parametersOf(CategoryPickMode.Income) },
            koin.get<PayeePickerViewModel> { parametersOf(PayeePickerArgs(OperationKind.EXPENSE, null)) },
            koin.get<TagPickerViewModel> { parametersOf(emptySet<app.moneta.core.model.tag.TagId>()) },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `WHEN payee picker resolved with a category EXPECT payee used with it first`() {
        // Prepare
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = dispatcher
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), pickerModule) }
        val koin = application.koin
        val expected = listOf("Bakery", "Garage")

        // Do
        var actual = emptyList<String>()
        try {
            runTest(dispatcher) {
                val account = koin.get<AccountRepository>().create(AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 11, 1), null))
                val food = koin.get<CategoryRepository>().create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
                val transport = koin.get<CategoryRepository>().create(CategoryInput(null, "Transport", CategoryKind.EXPENSE, false, null, null))
                val payees = koin.get<PayeeRepository>()
                val bakery = payees.create("Bakery")
                val garage = payees.create("Garage")
                val operations = koin.get<OperationRepository>()
                operations.create(OperationInput(LocalDate(2026, 11, 1), OperationDetails.Expense(account, 100, food, bakery), null, emptySet()))
                listOf(2, 3).forEach { operations.create(OperationInput(LocalDate(2026, 11, it), OperationDetails.Expense(account, 100, transport, garage), null, emptySet())) }
                val viewModel = koin.get<PayeePickerViewModel> { parametersOf(PayeePickerArgs(OperationKind.EXPENSE, food)) }
                backgroundScope.launch { viewModel.state.collect {} }
                advanceUntilIdle()
                actual = viewModel.state.value.items.map { it.name }
            }
        } finally {
            Dispatchers.resetMain()
            application.close()
        }

        // Check
        assertEquals(expected, actual)
    }
}
