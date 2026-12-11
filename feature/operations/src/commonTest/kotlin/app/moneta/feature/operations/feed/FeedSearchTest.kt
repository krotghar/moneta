package app.moneta.feature.operations.feed

import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import kotlin.test.Test
import kotlin.test.assertEquals

private val names = FeedSearch.Names.of(listOf(card, usdCard), listOf(food, cafe, taxi, salary), listOf(pizzeria), listOf(homeTag, tripTag))

private val lunch = Operation(
    id = firstOperationId,
    date = today,
    details = OperationDetails.Expense(cardId, 4_130_050, cafeId, pizzeriaId),
    comment = "Обед с коллегами",
    tagIds = setOf(tripTagId),
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    meta = meta,
)
private val taxiRide = lunch.copy(
    id = secondOperationId,
    details = OperationDetails.Expense(usdCardId, 2_000, taxiId, null, original = Money(780_000, AMD), conversionSource = ConversionSource.BANK_NONCASH),
    comment = null,
    tagIds = emptySet(),
)
private val operations = listOf(lunch, taxiRide)

class FeedSearchTest {

    private fun found(query: String): List<Operation> = operations.filter { FeedSearch.of(query).matches(it, names) }

    @Test
    fun `WHEN query is part of the payee in another case EXPECT the operation found`() {
        // Prepare
        val expected = listOf(lunch)

        // Do
        val actual = found("ПИЦЦ")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query is part of the comment EXPECT the operation found`() {
        // Prepare
        val expected = listOf(lunch)

        // Do
        val actual = found("коллег")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query is the parent of the category EXPECT the operation found`() {
        // Prepare
        val expected = listOf(lunch)

        // Do
        val actual = found("еда")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query is a tag EXPECT the operation found`() {
        // Prepare
        val expected = listOf(lunch)

        // Do
        val actual = found("поездк")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query is an account name EXPECT its operations found`() {
        // Prepare
        val expected = listOf(taxiRide)

        // Do
        val actual = found("usd")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN number with spaces matches the whole part of an amount EXPECT kopecks ignored`() {
        // Prepare
        val expected = listOf(lunch)

        // Do
        val actual = found("41 300")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN number matches the original amount of a foreign purchase EXPECT the operation found`() {
        // Prepare
        val expected = listOf(taxiRide)

        // Do
        val actual = found("7800")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN number is only a part of an amount EXPECT nothing found`() {
        // Prepare
        val expected = emptyList<Operation>()

        // Do
        val actual = found("4130")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query is blank EXPECT everything found`() {
        // Prepare
        val expected = operations

        // Do
        val actual = found("  ")

        // Check
        assertEquals(expected, actual)
    }
}
