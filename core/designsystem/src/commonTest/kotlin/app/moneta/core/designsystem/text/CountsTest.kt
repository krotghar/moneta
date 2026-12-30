package app.moneta.core.designsystem.text

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals

class CountsTest {

    @Test
    fun `WHEN a name is counted EXPECT the count after a dot`() {
        // Prepare
        val expected = "Архив · 3"

        // Do
        val actual = countLabel(Words.ARCHIVE, 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overspent envelopes are titled EXPECT count and total`() {
        // Prepare
        val expected = "Перерасход · 2 конверта · 3\u2006\u2060120\u00A0֏"

        // Do
        val actual = overspentTitle(2, Money(312_000, CurrencyCode("AMD")))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized operations are counted EXPECT the plural form`() {
        // Prepare
        val expected = "2 операции без категории"

        // Do
        val actual = uncategorizedCount(2)

        // Check
        assertEquals(expected, actual)
    }
}
