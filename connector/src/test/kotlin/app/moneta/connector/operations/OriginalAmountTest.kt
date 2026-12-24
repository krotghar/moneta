package app.moneta.connector.operations

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.BankRate
import app.moneta.core.model.rate.BankRateType
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BankRateRepository
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val EXPENSE = arrayOf<Pair<String, Any?>>("kind" to "expense", "account" to "Карта")
private val TWENTY_DOLLARS = arrayOf<Pair<String, Any?>>("original_amount" to "20", "original_currency" to "usd")

/** Валюты без сохранённого курса доходят только до ошибки: иначе тест пошёл бы за курсом в сеть. */
class OriginalAmountTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    @Test
    fun `WHEN both amounts are given EXPECT them saved as exact`() = runBlocking {
        // Prepare
        val expected = listOf<Any?>(
            OperationDetails.Expense(family.card, 820_000, null, null, Money(2_000, USD), ConversionSource.MANUAL), "20.00 USD", null,
        )

        // Do
        val reply = family.add(*EXPENSE, *TWENTY_DOLLARS, "amount" to "8200")
        val actual = listOf<Any?>(family.operations().single().details, reply.text("original"), reply.text("amount_estimated"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the charged amount is unknown EXPECT an estimate by the stored rate marked as such`() = runBlocking {
        // Prepare
        val note = "Сумма в AMD — оценка по курсу на 2030-03-17, банк мог списать иначе. Скажи об этом пользователю; " +
            "точную сумму поправь через update_operation"
        val expected = listOf<Any?>(
            OperationDetails.Expense(family.card, 800_000, family.food, null, Money(2_000, USD), ConversionSource.CBA), "true", listOf(note),
        )

        // Do
        val reply = family.add(*EXPENSE, *TWENTY_DOLLARS, "category" to "Еда")
        val actual = listOf<Any?>(family.operations().single().details, reply.text("amount_estimated"), reply.notes())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account has a bank EXPECT the estimate by its card rate`() = runBlocking {
        // Prepare
        family.onPhone { it.get<AccountRepository>().updateRateSettings(family.card, Bank.ACBA, null) }
        // Курсы банков поддельный сервер не отдаёт: снимок кладётся в реплику коннектора.
        family.harness.replicas.use(family.alice) { replica ->
            replica.refresh()
            val sell = FixedDecimal.parse("410")
            val snapshot = BankRate(TODAY, Bank.ACBA, BankRateType.CARD, USD, null, sell, family.clock.now())
            replica.koin.get<BankRateRepository>().saveSnapshot(TODAY, listOf(snapshot))
        }
        val expected: OperationDetails =
            OperationDetails.Expense(family.card, 820_000, null, null, Money(2_000, USD), ConversionSource.BANK_CARD)

        // Do
        family.add(*EXPENSE, *TWENTY_DOLLARS)
        val actual = family.operations().single().details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the purchase currency is corrected EXPECT the same number estimated in it`() = runBlocking {
        // Prepare
        val today = LocalDate(2030, 3, 17)
        family.backend.rates[family.alice.familyId] = listOf(family.rate(today, "USD", 400), family.rate(today, "EUR", 500))
        val id = family.add(*EXPENSE, *TWENTY_DOLLARS).id
        val expected: OperationDetails =
            OperationDetails.Expense(family.card, 1_000_000, null, null, Money(2_000, CurrencyCode("EUR")), ConversionSource.CBA)

        // Do
        family.update(id, "original_currency" to "EUR")
        val actual = family.operation(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the stored rate is older than ten days EXPECT the amount asked for`() = runBlocking {
        // Prepare
        family.backend.rates[family.alice.familyId] = listOf(family.rate(LocalDate(2030, 3, 6), "USD", 400))
        val expected = "Нет свежего курса USD на 2030-03-17: передай amount — сколько списалось со счёта в AMD" to family.serverState()

        // Do
        val actual = family.add(*EXPENSE, *TWENTY_DOLLARS).text to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the purchase cannot be converted EXPECT the reason`() = runBlocking {
        // Prepare
        val together = "original_amount и original_currency передают только вместе"
        val expected = listOf(
            "Нет свежего курса EUR на 2030-03-17: передай amount — сколько списалось со счёта в AMD",
            "Неизвестная валюта «евро»: нужен код из трёх букв, например USD",
            "Валюта покупки совпадает с валютой счёта: передай только amount",
            together,
            together,
            "Для будущей операции нужна amount в валюте счёта: исходная валюта у запланированной не хранится",
        )

        // Do
        val actual = listOf(
            family.add(*EXPENSE, "original_amount" to "20", "original_currency" to "EUR"),
            family.add(*EXPENSE, "original_amount" to "20", "original_currency" to "евро"),
            family.add(*EXPENSE, "original_amount" to "20", "original_currency" to "AMD"),
            family.add(*EXPENSE, "original_amount" to "20", "amount" to "1"),
            family.add(*EXPENSE, "original_currency" to "USD", "amount" to "1"),
            family.add(*EXPENSE, *TWENTY_DOLLARS, "date" to "2030-03-18"),
        ).map { it.text }

        // Check
        assertEquals(expected, actual)
    }
}
