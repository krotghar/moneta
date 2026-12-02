package app.moneytracker.core.designsystem.mapping

import app.moneytracker.core.model.rate.Bank
import kotlin.test.Test
import kotlin.test.assertEquals

class BankLabelsTest {

    @Test
    fun `WHEN every bank is labelled EXPECT non-empty names`() {
        // Do
        val actual = Bank.entries.filter { bankName(it).isBlank() || bankNameGenitive(it).isBlank() }

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN asking which banks use rate am EXPECT all but Ardshinbank and ACBA`() {
        // Prepare
        val expected = Bank.entries.toSet() - setOf(Bank.ARDSHINBANK, Bank.ACBA)

        // Do
        val actual = Bank.entries.filter { usesRateAm(it) }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reading form banks EXPECT Ardshinbank IDBank ACBA`() {
        // Prepare
        val expected = listOf(Bank.ARDSHINBANK, Bank.IDBANK, Bank.ACBA)

        // Do
        val actual = FORM_BANKS

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN labelling the source of a form bank EXPECT rate am mention only for IDBank`() {
        // Prepare
        val expected = listOf(Bank.IDBANK)

        // Do
        val actual = FORM_BANKS.filter { "rate.am" in bankSourceLabel(it) }

        // Check
        assertEquals(expected, actual)
    }
}
