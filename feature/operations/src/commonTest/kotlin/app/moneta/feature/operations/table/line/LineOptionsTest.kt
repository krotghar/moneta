package app.moneta.feature.operations.table.line

import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.foodId
import app.moneta.feature.operations.feed.meta
import app.moneta.feature.operations.feed.oldAccountId
import app.moneta.feature.operations.feed.pizzeriaId
import app.moneta.feature.operations.feed.today
import app.moneta.feature.operations.feed.usdCardId
import app.moneta.feature.operations.table.logic.depositId
import app.moneta.feature.operations.table.logic.operationId
import app.moneta.feature.operations.table.logic.refsWith
import kotlin.test.Test
import kotlin.test.assertEquals

private val refs = refsWith()
private val empty = LineDraft(EntryKind.Expense, today, cardId)
private val pizza = Operation(operationId(1), today, OperationDetails.Expense(cardId, 500_000, cafeId, pizzeriaId), null, emptySet(), null, null, null, meta)
private val toDeposit = pizza.copy(details = OperationDetails.Transfer(cardId, 1, depositId, 1, null))
private val history = listOf(pizza)

class LineOptionsTest {

    @Test
    fun `WHEN the payee has a usual category EXPECT it taken until the user chooses`() {
        // Prepare
        val expected = listOf(cafeId, null, foodId)

        // Do
        val typed = LineOptions.withPayee(empty, "пиццерия", refs, history)
        val other = LineOptions.withPayee(typed, "Кофе", refs, history)
        val chosen = LineOptions.withPayee(LineOptions.withCategory(other, foodId), "Пиццерия", refs, history)
        val actual = listOf(typed.categoryId, other.categoryId, chosen.categoryId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the name typed is a new one EXPECT it offered after those that start so`() {
        // Prepare
        val expected = listOf(
            listOf(PayeeChoice("Пиццерия", false), PayeeChoice("Пиц", true)),
            listOf(PayeeChoice("Пиццерия", false)),
        )

        // Do
        val actual = listOf("Пиц", "ПИЦЦЕРИЯ").map { LineOptions.payees(empty, it, refs, history) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN names are alike EXPECT the same first, then by the start of the name and of a word, and a new one first only without them`() {
        // Prepare
        val known = listOf("Кафе Озёрное", "Озёрный край", "Заозёрье", "озерный", "Jazzve")
        fun old(vararg names: String) = names.map { PayeeChoice(it, new = false) }
        val expected = listOf(
            old("Озёрный край", "озерный", "Кафе Озёрное", "Заозёрье") + PayeeChoice("озер", true),
            old("озерный", "Озёрный край"),
            old("озерный", "Озёрный край"),
            old("Jazzve") + PayeeChoice("jaz", true),
            listOf(PayeeChoice("zve", true)) + old("Jazzve"),
            listOf(PayeeChoice("Чай", true)),
        )

        // Do
        val actual = listOf("озер", "ОЗЁРНЫЙ", "озерный ", "jaz", "zve", "Чай").map { LineOptions.payees(it, known) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more names are alike than the list holds EXPECT the new one still in it`() {
        // Prepare
        val known = List(80) { "Кафе $it" }
        val expected = 51 to PayeeChoice("каф", true)

        // Do
        val shown = LineOptions.payees("каф", known)
        val actual = shown.size to shown.last()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the amount speaks EXPECT the category offered`() {
        // Prepare
        val expected = listOf(cafeId)

        // Do
        val actual = LineOptions.byAmount(empty.copy(amount = "5000"), refs, history).map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee gives a category EXPECT nothing offered by the amount`() {
        // Prepare
        val line = empty.copy(payee = "Пиццерия", amount = "5000")
        val expected = 0

        // Do
        val actual = LineOptions.byAmount(line, refs, history).size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kind changes EXPECT the chosen category dropped and a transfer given its target`() {
        // Prepare
        val expected = listOf<Any?>(null, false, null, depositId)
        val chosen = LineOptions.withCategory(empty, foodId)

        // Do
        val income = LineOptions.withKind(chosen, EntryKind.Income, refs, history)
        val transfer = LineOptions.withKind(income, EntryKind.Transfer, refs, listOf(toDeposit))
        val actual = listOf(income.categoryId, income.categoryChosen, transfer.categoryId, transfer.toAccountId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a line with a payee becomes a transfer EXPECT the name kept at the start of the comment`() {
        // Prepare
        val line = empty.copy(payee = "Кофе ", comment = "с собой")
        val expected = "" to "Кофе · с собой"

        // Do
        val transfer = LineOptions.withKind(line, EntryKind.Transfer, refs, history)
        val actual = transfer.payee to transfer.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account of a transfer becomes its target EXPECT another target`() {
        // Prepare
        val line = LineDraft(EntryKind.Transfer, today, cardId, depositId)
        val expected = true

        // Do
        val changed = LineOptions.withAccount(line, depositId, refs, history)
        val actual = changed.toAccountId != null && changed.toAccountId != depositId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the line starts under a chip of an account EXPECT it, an archived one passed over`() {
        // Prepare
        val expected = listOf(usdCardId, cardId)

        // Do
        val actual = listOf(usdCardId, oldAccountId).map { LineOptions.start(refs, history, filtered = it, preferred = null).accountId }

        // Check
        assertEquals(expected, actual)
    }
}
