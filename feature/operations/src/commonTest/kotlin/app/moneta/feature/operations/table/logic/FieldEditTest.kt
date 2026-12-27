package app.moneta.feature.operations.table.logic

import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.feature.operations.feed.USD
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.homeTagId
import app.moneta.feature.operations.feed.pizzeriaId
import app.moneta.feature.operations.feed.taxiId
import app.moneta.feature.operations.feed.tripTagId
import app.moneta.feature.operations.feed.usdCardId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class FieldEditTest {

    private fun inputOf(operation: Operation) = OperationInput(operation.date, operation.details, operation.comment, operation.tagIds)

    @Test
    fun `WHEN category of a foreign purchase is changed EXPECT original and source kept`() {
        // Prepare
        val expected = inputOf(foreignPurchase).copy(
            details = OperationDetails.Expense(cardId, 780_000, taxiId, pizzeriaId, Money(2_000, USD), ConversionSource.IMPORT),
        )

        // Do
        val actual = foreignPurchase.with(FieldEdit.SetCategory(taxiId))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee of a foreign purchase is removed EXPECT original and source kept`() {
        // Prepare
        val expected = inputOf(foreignPurchase).copy(
            details = OperationDetails.Expense(cardId, 780_000, cafeId, null, Money(2_000, USD), ConversionSource.IMPORT),
        )

        // Do
        val actual = foreignPurchase.with(FieldEdit.SetPayee(null))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of several tags is removed EXPECT the others kept`() {
        // Prepare
        val expected = inputOf(expense).copy(tagIds = setOf(tripTagId))

        // Do
        val actual = expense.with(FieldEdit.SetTag(homeTagId, on = false))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag is added EXPECT the others kept`() {
        // Prepare
        val expected = inputOf(expense)

        // Do
        val actual = expense.copy(tagIds = setOf(tripTagId)).with(FieldEdit.SetTag(homeTagId, on = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comment of a transfer between currencies is changed EXPECT both amounts kept`() {
        // Prepare
        val expected = OperationInput(
            LocalDate(2026, 11, 28),
            OperationDetails.Transfer(cardId, 780_000, usdCardId, 2_000, null),
            "обмен",
            setOf(homeTagId, tripTagId),
        )

        // Do
        val actual = exchange.with(FieldEdit.SetComment("обмен"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comment is blank EXPECT none`() {
        // Prepare
        val expected = inputOf(expense).copy(comment = null)

        // Do
        val actual = expense.with(FieldEdit.SetComment("  ").normalized())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category of a given debt is changed EXPECT person and direction kept`() {
        // Prepare
        val expected = inputOf(givenDebt).copy(details = OperationDetails.Debt(cardId, 300_000, DebtDirection.GIVEN, friendId, taxiId))

        // Do
        val actual = givenDebt.with(FieldEdit.SetCategory(taxiId))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount, date and account of an expense are changed EXPECT only the named field new`() {
        // Prepare
        val expected = listOf(
            inputOf(expense).copy(details = OperationDetails.Expense(cardId, 900, cafeId, pizzeriaId)),
            inputOf(expense).copy(date = LocalDate(2026, 11, 1)),
            inputOf(expense).copy(details = OperationDetails.Expense(cashId, 500_000, cafeId, pizzeriaId)),
        )

        // Do
        val actual = listOf(FieldEdit.SetAmount(900), FieldEdit.SetDate(LocalDate(2026, 11, 1)), FieldEdit.SetAccount(cashId))
            .map { expense.with(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN present values are asked EXPECT them taken from the operation`() {
        // Prepare
        val expected = listOf(
            FieldEdit.SetCategory(cafeId), FieldEdit.SetPayee(pizzeriaId), FieldEdit.SetComment("обед"), FieldEdit.SetAmount(500_000),
            FieldEdit.SetDate(LocalDate(2026, 11, 28)), FieldEdit.SetAccount(cardId), FieldEdit.SetTag(homeTagId, on = true),
        )

        // Do
        val actual = listOf(
            FieldEdit.SetCategory(null), FieldEdit.SetPayee(null), FieldEdit.SetComment(null), FieldEdit.SetAmount(1),
            FieldEdit.SetDate(LocalDate(2026, 1, 1)), FieldEdit.SetAccount(cashId), FieldEdit.SetTag(homeTagId, on = false),
        ).map { expense.current(it) }

        // Check
        assertEquals(expected, actual)
    }
}
