package app.moneta.feature.debts.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.debts.logic.DebtBalanceUi
import app.moneta.feature.debts.logic.DebtGroupUi
import app.moneta.feature.debts.logic.DebtHistoryRowUi
import app.moneta.feature.debts.logic.DebtPersonUi
import app.moneta.feature.debts.logic.DebtRowUi
import app.moneta.feature.debts.logic.DebtsContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private const val NB = "\u00A0"
private val id = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val inDollars = DebtRowUi(id, "Арам", "А", CategoryColor.Blue, "с 12 октября", Money(10_000, USD), converted = Money(3_900_000, AMD))
private val everyone = DebtsContent(DebtGroupUi(Money(3_900_000, AMD), listOf(inDollars)), DebtGroupUi(Money(0, AMD), emptyList()), emptyList(), emptySet())
private val sign = OperationAvatar.Category("undo", CategoryColor.Graphite)
private fun operation(number: Int) = OperationId(Uuid.parse("00000000-0000-0000-0000-00000000006$number"))
private val aram = DebtPersonUi(
    payeeId = id, name = "Арам", initial = "А", color = CategoryColor.Blue, settled = false,
    balances = listOf(DebtBalanceUi("Мне должны", Money(10_000, USD), null, owedToMe = true), DebtBalanceUi("Я должен", Money(500_000, AMD), null)),
    settledTitle = "Никто никому не должен", settledNote = null, returnLabel = "Вернули", returnKind = "RETURN", defaultKind = "RETURN", history = emptyList(),
)

class IosDebtsTest {

    @Test
    fun `WHEN debts go both ways in two currencies EXPECT each named and only the dollars converted`() {
        // Prepare
        val expected = listOf(
            IosPersonItem.Balance(USD, "Мне должны", "100,00$NB$", "≈${NB}39\u2006\u2060000$NB֏"),
            IosPersonItem.Balance(AMD, "Я должен", "5\u2006\u2060000$NB֏", null),
        )

        // Do
        val actual = iosPerson(aram, everyone).filterIsInstance<IosPersonItem.Balance>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN everything is returned EXPECT no button of a return`() {
        // Prepare
        val expected = listOf("Дал" to "GIVE", "Взял" to "TAKE")

        // Do
        val actual = iosPerson(aram.copy(settled = true, balances = emptyList()), everyone).filterIsInstance<IosPersonItem.Buttons>().single().kinds

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt has turned over EXPECT the rows after it say who owes`() {
        // Prepare
        val given = DebtHistoryRowUi(operation(1), "Дал в долг", "", sign, Money(10_000, AMD), AmountKind.Expense, saldoAfter = Money(10_000, AMD))
        val returned = DebtHistoryRowUi(operation(2), "Вернули долг", "", sign, Money(15_000, AMD), AmountKind.Income, saldoAfter = Money(-5_000, AMD))
        val expected = listOf("−50$NB֏" to true, "100$NB֏" to false)

        // Do
        val actual = iosPerson(aram.copy(history = listOf(returned, given)), everyone).filterIsInstance<IosPersonItem.Operation>().map { it.left to it.iOwe }

        // Check
        assertEquals(expected, actual)
    }
}
