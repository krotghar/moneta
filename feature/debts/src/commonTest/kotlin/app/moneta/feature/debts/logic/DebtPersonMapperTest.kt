package app.moneta.feature.debts.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.debt.DebtBalance
import app.moneta.core.model.debt.DebtHistoryRow
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private const val SEP = " ⁠"
private const val DRAM = " ֏"
private val today = LocalDate(2026, 12, 2)
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val names = mapOf(card to "Карта Ameria")
private val aramId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))

private val owedPerson = DebtPerson(aramId, "Арам", listOf(DebtBalance(AMD, 50_000, LocalDate(2026, 10, 12), 80_000, 30_000)), LocalDate(2026, 11, 25))
private val owingPerson = DebtPerson(aramId, "Арам", listOf(DebtBalance(AMD, -20_000, LocalDate(2026, 11, 3), 20_000, 0)), LocalDate(2026, 11, 3))
private val partlyPaidPerson = DebtPerson(
    aramId,
    "Арам",
    listOf(
        DebtBalance(AMD, 700_000, LocalDate(2026, 11, 25), 700_000, 0),
        DebtBalance(USD, -10_000, LocalDate(2026, 11, 3), 10_000, 0),
    ),
    LocalDate(2026, 11, 25),
)
private val settledPerson = DebtPerson(aramId, "Арам", listOf(DebtBalance(AMD, 0, null, 0, 0)), LocalDate(2026, 12, 1))

private fun id(n: Long) = OperationId(Uuid.fromLongs(0, n))

private val lendRow = DebtHistoryRow(id(1), LocalDate(2026, 10, 12), card, DebtDirection.GIVEN, 80_000, AMD, 80_000, null)
private val returnRow = DebtHistoryRow(id(2), LocalDate(2026, 11, 25), card, DebtDirection.RECEIVED, 30_000, AMD, 50_000, "частью")
private val borrowRow = DebtHistoryRow(id(3), LocalDate(2026, 11, 3), card, DebtDirection.RECEIVED, 20_000, AMD, -20_000, null)
private val payBackRow = DebtHistoryRow(id(4), LocalDate(2026, 12, 1), card, DebtDirection.GIVEN, 20_000, AMD, 0, null)

class DebtPersonMapperTest {

    @Test
    fun `WHEN the person owes the user EXPECT card with given and returned amounts`() {
        // Prepare
        val expected = listOf(
            DebtBalanceUi("Мне должны", Money(50_000, AMD), "выдано 800$DRAM · возвращено 300$DRAM", owedToMe = true),
        )

        // Do
        val actual = DebtPersonMapper.ui(owedPerson, emptyList(), names, today).balances

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user owes EXPECT card with taken amount and the return button named in first person`() {
        // Prepare
        val expected = Triple(
            listOf(DebtBalanceUi("Я должен", Money(20_000, AMD), "взято 200$DRAM")),
            "Вернул",
            DebtPersonMapper.KIND_RETURN,
        )

        // Do
        val ui = DebtPersonMapper.ui(owingPerson, emptyList(), names, today)
        val actual = Triple(ui.balances, ui.returnLabel, ui.returnKind)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the person owes the user EXPECT return button named as received`() {
        // Prepare
        val expected = "Вернули"

        // Do
        val actual = DebtPersonMapper.ui(owedPerson, emptyList(), names, today).returnLabel

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user paid a debt back in another currency EXPECT return button still in first person`() {
        // Prepare
        val expected = "Вернул"

        // Do
        val actual = DebtPersonMapper.ui(partlyPaidPerson, emptyList(), names, today).returnLabel

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the person is settled EXPECT title no balances and the date of the last return`() {
        // Prepare
        val expected = Triple(DebtPersonMapper.SETTLED_TITLE, emptyList<DebtBalanceUi>(), "последний возврат — 1 декабря")

        // Do
        val ui = DebtPersonMapper.ui(settledPerson, listOf(payBackRow, borrowRow), names, today)
        val actual = Triple(ui.settledTitle, ui.balances, ui.settledNote)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt is open EXPECT a new operation to start as a return`() {
        // Prepare
        val expected = DebtPersonMapper.KIND_RETURN

        // Do
        val actual = DebtPersonMapper.ui(owedPerson, emptyList(), names, today).defaultKind

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the person is settled EXPECT a new operation to start as a give`() {
        // Prepare
        val expected = DebtPersonMapper.KIND_GIVE

        // Do
        val actual = DebtPersonMapper.ui(settledPerson, emptyList(), names, today).defaultKind

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history has give and return EXPECT titles second lines and saldo after`() {
        // Prepare
        val expected = listOf(
            DebtHistoryRowUi(
                id(2), "Вернули долг", "25 ноя · Карта Ameria · частью", OperationAvatar.Category("undo", CategoryColor.Graphite),
                Money(30_000, AMD), AmountKind.Income, Money(50_000, AMD),
            ),
            DebtHistoryRowUi(
                id(1), "Дал в долг", "12 окт · Карта Ameria", OperationAvatar.Category("call_made", CategoryColor.Graphite),
                Money(80_000, AMD), AmountKind.Expense, Money(80_000, AMD),
            ),
        )

        // Do
        val actual = DebtPersonMapper.ui(owedPerson, listOf(returnRow, lendRow), names, today).history

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history has borrow and paying back EXPECT titles of the user's own debt`() {
        // Prepare
        val expected = listOf("Вернул долг", "Взял в долг")

        // Do
        val actual = DebtPersonMapper.ui(owingPerson, listOf(payBackRow, borrowRow), names, today).history.map { it.title }

        // Check
        assertEquals(expected, actual)
    }
}
