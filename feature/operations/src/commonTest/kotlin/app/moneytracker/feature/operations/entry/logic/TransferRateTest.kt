package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val JPY = CurrencyCode("JPY")
private const val NBSP = " "
private const val THOUSANDS = "\u2009\u2060"

class TransferRateTest {

    @Test
    fun `WHEN dollars go to drams EXPECT rate of one dollar`() {
        // Prepare
        val expected = "1${NBSP}$ = 387,50${NBSP}֏"

        // Do
        val actual = TransferRate.text(Money(500_00, USD), Money(193_750_00, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN drams go to dollars EXPECT same rate of one dollar`() {
        // Prepare
        val expected = "1${NBSP}$ = 387,50${NBSP}֏"

        // Do
        val actual = TransferRate.text(Money(193_750_00, AMD), Money(500_00, USD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no minor units EXPECT rate by whole units`() {
        // Prepare
        val expected = "1${NBSP}$ = 150,00${NBSP}JPY"

        // Do
        val actual = TransferRate.text(Money(10_00, USD), Money(1_500, JPY))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is empty EXPECT no rate`() {
        // Prepare
        val to = Money(0, AMD)

        // Do
        val actual = TransferRate.text(Money(500_00, USD), to)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN currencies are the same EXPECT no rate`() {
        // Prepare
        val to = Money(100_00, AMD)

        // Do
        val actual = TransferRate.text(Money(100_00, AMD), to)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN second amount is empty EXPECT day hint without difference`() {
        // Prepare
        val expected = "По курсу дня вышло бы 194${THOUSANDS}100${NBSP}֏"

        // Do
        val actual = TransferRate.dayHint(null, Money(194_100_00, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN second amount differs from the day rate EXPECT difference in hint`() {
        // Prepare
        val expected = "По курсу дня вышло бы 194${THOUSANDS}100${NBSP}֏ — разница 350${NBSP}֏"

        // Do
        val actual = TransferRate.dayHint(Money(193_750_00, AMD), Money(194_100_00, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN second amount equals the day rate EXPECT hint without difference`() {
        // Prepare
        val expected = "По курсу дня вышло бы 194${THOUSANDS}100${NBSP}֏"

        // Do
        val actual = TransferRate.dayHint(Money(194_100_00, AMD), Money(194_100_00, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no rate of the day EXPECT no hint`() {
        // Prepare
        val to = Money(193_750_00, AMD)

        // Do
        val actual = TransferRate.dayHint(to, null)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN number of the rate asked EXPECT only formatted rate`() {
        // Prepare
        val expected = "387,50"

        // Do
        val actual = TransferRate.number(Money(500_00, USD), Money(193_750_00, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN number of the rate overflows EXPECT null`() {
        // Prepare
        val from = Money(Long.MAX_VALUE, USD)

        // Do
        val actual = TransferRate.number(from, Money(193_750_00, AMD))

        // Check
        assertNull(actual)
    }
}
