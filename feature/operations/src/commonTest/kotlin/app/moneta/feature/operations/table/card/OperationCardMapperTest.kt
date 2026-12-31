package app.moneta.feature.operations.table.card

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.feed.AMD
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.meta
import app.moneta.feature.operations.feed.usdCardId
import app.moneta.feature.operations.table.TableBase
import app.moneta.feature.operations.table.logic.TableRefs
import app.moneta.feature.operations.table.logic.TableRowMapper
import app.moneta.feature.operations.table.logic.exchange
import app.moneta.feature.operations.table.logic.expense
import app.moneta.feature.operations.table.logic.foreignPurchase
import app.moneta.feature.operations.table.logic.givenDebt
import app.moneta.feature.operations.table.logic.operationId
import app.moneta.feature.operations.table.logic.refsWith
import app.moneta.feature.operations.table.logic.transferOut
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private const val NNBSP = "\u2006\u2060"

class OperationCardMapperTest {

    private fun map(operation: Operation, refs: TableRefs = refsWith()): OperationCardUi =
        OperationCardMapper.map(TableRowMapper.map(listOf(operation), refs, emptySet()).rows.single(), operation, refs)

    private val plain = map(expense)

    @Test
    fun `WHEN operation is a transfer out of the budget EXPECT where it went and the envelope`() {
        // Prepare
        val expected = plain.copy(toAccount = "Вклад")

        // Do
        val actual = map(transferOut)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is a transfer between currencies EXPECT what it brought and no envelope`() {
        // Prepare
        val expected = plain.copy(amountNote = "Зачислено 20,00\u00A0$", toAccount = map(exchange).toAccount, envelopeTitle = null)

        // Do
        val actual = map(exchange)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is a purchase in another currency EXPECT its original amount`() {
        // Prepare
        val expected = plain.copy(amountNote = "Исходная сумма 20,00\u00A0$")

        // Do
        val actual = map(foreignPurchase)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is in another currency EXPECT the amount in the main one and the rate`() {
        // Prepare
        val operation = expense.copy(details = OperationDetails.Expense(usdCardId, 2_000, null, null))
        val expected = "≈ 7${NNBSP}800\u00A0֏ по курсу 390\u00A0֏"

        // Do
        val actual = map(operation).amountNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is a given debt with a category EXPECT its envelope`() {
        // Prepare
        val expected = plain

        // Do
        val actual = map(givenDebt)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has the tag of the assistant EXPECT it named after the author`() {
        // Prepare
        val base = refsWith()
        val ai = Tag(TagId(Uuid.fromLongs(9, 9)), "ai", false, null, meta)
        val refs = TableRefs(
            base.accounts, base.categories, base.names.payees.values.toList(), listOf(ai), base.mainCurrency, base.rates, base.authors, base.today,
        )
        val expected = "Добавил(а): Вера" to true

        // Do
        val actual = map(expense.copy(tagIds = setOf(ai.id)), refs).recorded.let { it.substringBefore(" ·") to it.endsWith(", через помощника") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no family EXPECT the moment it was recorded`() {
        // Prepare
        val base = refsWith()
        val refs = TableRefs(base.accounts, base.categories, emptyList(), emptyList(), base.mainCurrency, base.rates, emptyMap(), base.today)
        val expected = "Записано"

        // Do
        val actual = map(expense, refs).recorded.substringBefore(' ')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is of a past month EXPECT the month named in the envelope`() {
        // Prepare
        val expected = "${plain.envelopeTitle} в октябре"

        // Do
        val actual = map(expense.copy(date = LocalDate(2026, 10, 28))).envelopeTitle

        // Check
        assertEquals(expected, actual)
    }

    private fun figure(minor: Long) = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(cafeId, YearMonth(2026, 11), Money(minor, AMD))))

    private fun envelope(given: Long, spent: Long) =
        Envelope(cafeId, figure(0), figure(given), figure(-spent), figure(given - spent), figure(0))

    @Test
    fun `WHEN envelope has money left and when it is overspent EXPECT both lines`() {
        // Prepare
        val expected = listOf(
            EnvelopeUi("потрачено 300\u00A0֏ из 400\u00A0֏", "осталось 100\u00A0֏", overspent = false),
            EnvelopeUi("потрачено 500\u00A0֏ из 400\u00A0֏", "перерасход 100\u00A0֏", overspent = true),
        )

        // Do
        val actual = listOf(envelope(40_000, 30_000), envelope(40_000, 50_000)).map(OperationCardMapper::envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee has more operations than fit EXPECT the latest others`() {
        // Prepare
        val others = (1..5).map { expense.copy(id = operationId(it), date = LocalDate(2026, 11, it)) }
        val foreign = transferOut.copy(id = operationId(9))
        val base = TableBase(TableRowMapper.map(others + expense + foreign, refsWith(), emptySet()), emptyList(), emptyList(), emptySet(), emptySet(), emptySet())
        val expected = listOf(operationId(5), operationId(4), operationId(3), operationId(2))

        // Do
        val actual = OperationCardMapper.others(expense, base, 4).map { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }
}
