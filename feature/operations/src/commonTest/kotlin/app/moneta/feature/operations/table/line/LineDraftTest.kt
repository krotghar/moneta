package app.moneta.feature.operations.table.line

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountOperator
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.oldAccountId
import app.moneta.feature.operations.feed.pizzeriaId
import app.moneta.feature.operations.feed.salaryId
import app.moneta.feature.operations.feed.today
import app.moneta.feature.operations.feed.usdCardId
import app.moneta.feature.operations.table.logic.depositId
import app.moneta.feature.operations.table.logic.refsWith
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals

private val refs = refsWith()
private val empty = LineDraft(EntryKind.Expense, today, cardId)
private val coffee = empty.copy(payee = "Кофе", categoryId = cafeId, amount = "1500+300")
private val transfer = LineDraft(EntryKind.Transfer, today, cardId, depositId, amount = "700")

class LineDraftTest {

    private fun LineDraft.checked(goalAccounts: Set<AccountId> = emptySet()): Any =
        when (val result = check(refs, goalAccounts)) {
            is LineCheck.Ready -> Triple(result.input, result.payee, result.plan)
            is LineCheck.Missing -> result.field to result.message
            LineCheck.Form -> "form"
        }

    @Test
    fun `WHEN the line is filled EXPECT the operation with the sum counted`() {
        // Prepare
        val details = OperationDetails.Expense(cardId, 180_000, cafeId, null)
        val expected: Any = Triple(OperationInput(today, details, "с собой", emptySet()), "Кофе", false)

        // Do
        val actual = coffee.copy(payee = " Кофе ", comment = " с собой ").checked()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a chosen account is deleted EXPECT its field and the account named`() {
        // Prepare
        val gone = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000ff"))
        val text = "Счёт удалён — выберите заново"
        val expected = listOf<Any>(LineField.ACCOUNT to text, LineField.CATEGORY to text, LineField.ACCOUNT to "Выберите счёт")

        // Do
        val actual = listOf(coffee.copy(accountId = gone), transfer.copy(toAccountId = gone), coffee.copy(accountId = null)).map { it.checked() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee is known in another case EXPECT it taken by id`() {
        // Prepare
        val expected = pizzeriaId

        // Do
        val actual = (coffee.copy(payee = "пиццерия").check(refs, emptySet()) as LineCheck.Ready)
            .input.details.let { (it as OperationDetails.Expense).payeeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date is after today EXPECT it planned`() {
        // Prepare
        val expected = listOf(false, true)

        // Do
        val actual = listOf(today, LocalDate(2026, 12, 1))
            .map { (coffee.copy(date = it).check(refs, emptySet()) as LineCheck.Ready).plan }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is typed EXPECT the amount asked for and nothing written`() {
        // Prepare
        val expected: Any = LineField.AMOUNT to null

        // Do
        val actual = empty.checked()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount is wrong EXPECT its field with the reason`() {
        // Prepare
        val expected: List<Any> = listOf(
            LineField.AMOUNT to "Не разобрать сумму",
            LineField.AMOUNT to "Не разобрать сумму",
            LineField.AMOUNT to "Сумма должна быть больше нуля",
        )

        // Do
        val actual = listOf("abc", "1,234", "0").map { coffee.copy(amount = it).checked() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is gone or the two are one EXPECT its field`() {
        // Prepare
        val expected: List<Any> = listOf(
            LineField.ACCOUNT to "Выберите счёт",
            LineField.ACCOUNT to "Счёт удалён — выберите заново",
            LineField.CATEGORY to "Выберите счёт",
            LineField.CATEGORY to "Выберите разные счета",
        )

        // Do
        val actual = listOf(
            coffee.copy(accountId = null),
            coffee.copy(accountId = oldAccountId),
            transfer.copy(toAccountId = null),
            transfer.copy(toAccountId = cardId),
        ).map { it.checked() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category does not suit the kind EXPECT its field`() {
        // Prepare
        val expected: Any = LineField.CATEGORY to "Эта категория операции не подходит"

        // Do
        val actual = coffee.copy(categoryId = salaryId).checked()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts differ in currency or have an open goal EXPECT the form`() {
        // Prepare
        val expected = List<Any>(4) { "form" }

        // Do
        val actual = listOf(
            transfer.copy(toAccountId = usdCardId).checked(),
            transfer.checked(goalAccounts = setOf(depositId)),
            transfer.checked(goalAccounts = setOf(cardId)),
            coffee.checked(goalAccounts = setOf(cardId)),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer is written EXPECT no payee and no category`() {
        // Prepare
        val details = OperationDetails.Transfer(cardId, 70_000, depositId, 70_000, null)
        val expected: Any = Triple(OperationInput(today, details, null, emptySet()), "", false)

        // Do
        val actual = transfer.copy(payee = "Кофе", categoryId = cafeId).checked()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the line is saved EXPECT the kind, the date and the accounts to stay`() {
        // Prepare
        val expected = LineDraft(EntryKind.Transfer, today, cardId, depositId)

        // Do
        val actual = transfer.copy(payee = "Кофе", categoryId = cafeId, categoryChosen = true, comment = "x").next()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day changes EXPECT a chosen date kept and the line's own moved, after a save too`() {
        // Prepare
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        val chosen = coffee.copy(dateChosen = true)
        val expected = listOf(tomorrow, tomorrow, today, today)

        // Do
        val actual = listOf(coffee, coffee.next(), chosen, chosen.next()).map { it.on(tomorrow).date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN anything is typed or chosen EXPECT the line to have text`() {
        // Prepare
        val expected = listOf(false, false, true, true, true, true)

        // Do
        val actual = listOf(
            empty,
            transfer.copy(amount = ""),
            empty.copy(payee = "К"),
            empty.copy(comment = "к"),
            empty.copy(amount = "1"),
            empty.copy(categoryChosen = true),
        ).map { it.hasText }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new payee goes to the form EXPECT the name ahead of the comment`() {
        // Prepare
        val expected = EntryDraft.empty(today, cardId, cafeId).copy(
            amount = AmountExpression(listOf("1500", "300"), listOf(AmountOperator.Plus)),
            comment = "Кофе · с собой",
        )

        // Do
        val actual = coffee.copy(comment = "с собой").toEntry(refs)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a known payee goes to the form EXPECT it by id and the comment as typed`() {
        // Prepare
        val expected = pizzeriaId to "с собой"

        // Do
        val actual = coffee.copy(payee = "Пиццерия", comment = "с собой").toEntry(refs).let { it.payeeId to it.comment }

        // Check
        assertEquals(expected, actual)
    }
}
