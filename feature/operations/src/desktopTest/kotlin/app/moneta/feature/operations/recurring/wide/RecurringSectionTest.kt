package app.moneta.feature.operations.recurring.wide

import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.testing.SwingThreadRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import org.junit.Rule

private val AMD = CurrencyCode("AMD")

private suspend fun RecurringScreen.rent(comment: String = "Аренда"): RecurringOperationId {
    val card = koin.get<AccountRepository>().create(AccountInput("Карта", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
    val details = OperationDetails.Expense(card, 1_200_000, null, null)
    val rule = RecurrenceRule(LocalDate(2026, 12, 10), null, PeriodUnit.MONTH, 1, monthDay = 10)
    return koin.get<RecurringOperationRepository>().create(RecurringOperationInput(details, comment, rule))
}

private suspend fun RecurringScreen.rentAndFinished() {
    val id = rent()
    val rules = koin.get<RecurringOperationRepository>()
    val details = rules.observeRecurringOperations().first().single { it.id == id }.details
    val over = RecurrenceRule(LocalDate(2026, 6, 1), LocalDate(2026, 7, 1), PeriodUnit.MONTH, 1, monthDay = 1)
    rules.create(RecurringOperationInput(details, "Рассрочка", over, LocalDate(2026, 8, 1)))
}

class RecurringSectionTest {
    @get:Rule
    val swing = SwingThreadRule()

    @Test
    fun `WHEN there are no rules EXPECT the empty section with a button`() {
        // Prepare
        val expected = listOf(true, true)

        // Do
        val actual = RecurringScreen().use { listOf(it.has("Регулярных пока нет"), it.has("Новая регулярная")) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is clicked EXPECT its form in the card`() {
        // Prepare
        val expected = listOf(false, true)

        // Do
        val actual = RecurringScreen(prepare = { rent() }).use {
            val before = it.has("Удалить")
            it.clickRow("Аренда")
            listOf(before, it.has("Удалить"))
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no rule is chosen EXPECT the nearest dates in the card`() {
        // Prepare
        val expected = true

        // Do
        val actual = RecurringScreen(prepare = { rent() }).use { it.has("Ближайшие") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is wide enough EXPECT the account column`() {
        // Prepare
        val expected = listOf(false, false, true)

        // Do
        val actual = listOf(1000, 1300, 1440).map { width ->
            RecurringScreen(width, prepare = { rent() }).use { it.has("Счёт") }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is a main currency EXPECT the monthly total above the table`() {
        // Prepare
        val total = formatAmount(Money(1_200_000, AMD), AmountSign.None, wholeUnits = true)
        val expected = true

        // Do
        val actual = RecurringScreen(
            prepare = {
                rent()
                koin.get<SettingsRepository>().setMainCurrency(AMD)
            },
        ).use { it.has("Обязательных трат около $total в месяц. Сами не проводятся: ждут «Провести» в операциях.") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no main currency EXPECT only the second sentence`() {
        // Prepare
        val expected = true

        // Do
        val actual = RecurringScreen(prepare = { rent() }).use { it.has("Сами не проводятся: ждут «Провести» в операциях.") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new rule is saved without amount EXPECT the error and the cursor in the field`() {
        // Prepare
        val expected = listOf(true, true)

        // Do
        val actual = RecurringScreen(prepare = { rent() }).use {
            it.click("Регулярная")
            it.type("Комментарий", "Свет")
            it.click("Сохранить")
            listOf(it.has("Введите сумму"), it.isFocused("Сумма, ֏"))
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc pressed on a changed form EXPECT the question`() {
        // Prepare
        val expected = true

        // Do
        val actual = RecurringScreen(prepare = { rent() }).use {
            it.clickRow("Аренда")
            it.type("Комментарий", "Квартира")
            it.press(Key.Escape)
            it.has("Есть несохранённые правки")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a form asked from elsewhere is saved EXPECT going back once`() {
        // Prepare
        val expected = 1

        // Do
        val actual = RecurringScreen(start = RecurringFormRoute(), prepare = { rent() }).use {
            it.type("Сумма, ֏", "500")
            it.click("Сохранить")
            it.closed
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a form asked from elsewhere is closed EXPECT going back`() {
        // Prepare
        val expected = 1

        // Do
        val actual = RecurringScreen(start = RecurringFormRoute(), prepare = { rent() }).use {
            it.press(Key.Escape)
            it.closed
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the finished group is clicked EXPECT no card opened`() {
        // Prepare
        val expected = false to true

        // Do
        val actual = RecurringScreen(prepare = { rentAndFinished() }).use {
            it.click("Завершённые · 1")
            it.has("Правило не найдено") to it.has("Ближайшие")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the arrow goes onto the finished group EXPECT the card kept`() {
        // Prepare
        val expected = false to true

        // Do
        val actual = RecurringScreen(prepare = { rentAndFinished() }).use {
            it.clickRow("Аренда")
            it.press(Key.DirectionDown)
            it.has("Правило не найдено") to it.has("Удалить")
        }

        // Check
        assertEquals(expected, actual)
    }
}
