package app.moneta.feature.debts.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.debt.DebtBalance
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private const val SEP = " ⁠"
private const val DRAM = " ֏"
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val today = LocalDate(2026, 12, 2)

private val amdCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val usdCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val currencies = mapOf(amdCard to AMD, usdCard to USD)

private val aramId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val karenId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000042"))
private val norayrId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000043"))
private val surenId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000044"))

private val aram = DebtPerson(aramId, "Арам", listOf(DebtBalance(AMD, 50_000, LocalDate(2026, 10, 12), 80_000, 30_000)), LocalDate(2026, 11, 25))
private val karen = DebtPerson(karenId, "Карен", listOf(DebtBalance(AMD, -20_000, LocalDate(2026, 11, 3), 20_000, 0)), LocalDate(2026, 11, 3))
private val norayr = DebtPerson(norayrId, "Норайр", listOf(DebtBalance(AMD, 0, null, 0, 0)), LocalDate(2026, 11, 20))
private val suren = DebtPerson(
    surenId, "Сурен",
    listOf(DebtBalance(AMD, 10_000, LocalDate(2026, 11, 28), 10_000, 0), DebtBalance(USD, 100, LocalDate(2026, 11, 29), 100, 0)),
    LocalDate(2026, 11, 29),
)

private val karenTook = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000061")), LocalDate(2026, 11, 3),
    OperationDetails.Debt(amdCard, 20_000, DebtDirection.RECEIVED, karenId), "на ремонт", emptySet(), null, null, null, meta,
)

private fun toMainWithoutDollars(money: Money): Money? = if (money.currency == AMD) money else null
private fun toMainWithDollars(money: Money): Money? = if (money.currency == AMD) money else Money(money.amountMinor * 400, AMD)

class DebtsMapperTest {

    @Test
    fun `WHEN people owe both ways and one is settled EXPECT groups with totals and settled list`() {
        // Prepare
        val expected = DebtsContent(
            owedToMe = DebtGroupUi(
                Money(50_000, AMD),
                listOf(
                    DebtRowUi(
                        aramId, "Арам", "А", avatarColor(aramId),
                        "с 12 октября · возвращено 300$DRAM из 800$DRAM", Money(50_000, AMD), since = LocalDate(2026, 10, 12),
                    ),
                ),
            ),
            iOwe = DebtGroupUi(
                Money(20_000, AMD),
                listOf(DebtRowUi(karenId, "Карен", "К", avatarColor(karenId), "с 3 ноября · на ремонт", Money(20_000, AMD), since = LocalDate(2026, 11, 3))),
            ),
            settled = listOf(DebtRowUi(norayrId, "Норайр", "Н", avatarColor(norayrId), "последняя операция 20 ноября", null)),
            missingRates = emptySet(),
        )

        // Do
        val actual = DebtsMapper.content(listOf(aram, karen, norayr), listOf(karenTook), currencies, AMD, ::toMainWithoutDollars, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance has neither returns nor comment EXPECT only the date`() {
        // Prepare
        val balance = DebtBalance(AMD, 10_000, LocalDate(2026, 11, 25), 10_000, 0)
        val expected = "с 25 ноября"

        // Do
        val actual = DebtsMapper.subtitle(balance, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cycle started in another year EXPECT the year in the date`() {
        // Prepare
        val balance = DebtBalance(AMD, 10_000, LocalDate(2025, 11, 25), 10_000, 0)
        val expected = "с 25 ноября 2025"

        // Do
        val actual = DebtsMapper.subtitle(balance, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN person owes in two currencies EXPECT a row for each currency in the same group`() {
        // Prepare
        val expected = listOf(Money(10_000, AMD), Money(100, USD))

        // Do
        val actual = DebtsMapper.content(listOf(suren), emptyList(), currencies, AMD, ::toMainWithDollars, today)
            .owedToMe.rows.map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt is in dollars EXPECT only its row with the amount in the main currency`() {
        // Prepare
        val expected = listOf(null, Money(40_000, AMD))

        // Do
        val actual = DebtsMapper.content(listOf(suren), emptyList(), currencies, AMD, ::toMainWithDollars, today)
            .owedToMe.rows.map { it.converted }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a currency has a rate EXPECT its rows converted into the group total`() {
        // Prepare
        val expected = Money(50_000, AMD)

        // Do
        val actual = DebtsMapper.content(listOf(suren), emptyList(), currencies, AMD, ::toMainWithDollars, today).owedToMe.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a currency has no rate EXPECT its row kept but out of the total and the currency reported`() {
        // Prepare
        val expected = Triple(Money(10_000, AMD), 2, setOf(USD))

        // Do
        val content = DebtsMapper.content(listOf(suren), emptyList(), currencies, AMD, ::toMainWithoutDollars, today)
        val actual = Triple(content.owedToMe.total, content.owedToMe.rows.size, content.missingRates)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN person has only operations after today EXPECT settled row says it is planned`() {
        // Prepare
        val onlyFuture = DebtPerson(aramId, "Арам", listOf(DebtBalance(AMD, 0, null, 0, 0)), LocalDate(2026, 12, 20))
        val expected = "запланирована на 20 декабря"

        // Do
        val actual = DebtsMapper.content(listOf(onlyFuture), emptyList(), currencies, AMD, ::toMainWithoutDollars, today).settled.single().subtitle

        // Check
        assertEquals(expected, actual)
    }
}
