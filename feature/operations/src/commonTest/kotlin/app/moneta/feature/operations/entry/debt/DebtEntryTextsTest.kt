package app.moneta.feature.operations.entry.debt

import app.moneta.core.model.money.CurrencyCode
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private const val SEP = " ⁠"
private const val DRAM = " ֏"

class DebtEntryTextsTest {

    @Test
    fun `WHEN others owe EXPECT meta says they owe`() {
        // Prepare
        val expected = "Вам должны 50${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.meta(5_000_000, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user owes EXPECT meta says the user owes`() {
        // Prepare
        val expected = "Вы должны 20${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.meta(-2_000_000, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saldo is zero EXPECT no meta`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = DebtEntryTexts.meta(0, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN give increases what others owe EXPECT new saldo hint`() {
        // Prepare
        val expected = "Станет: вам должны 70${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.GIVE, 5_000_000, 2_000_000, AMD, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN take offsets what others owe EXPECT offset hint`() {
        // Prepare
        val expected = "Взаимозачёт: станет вам должны 30${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.TAKE, 5_000_000, 2_000_000, AMD, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return pays part EXPECT remainder hint`() {
        // Prepare
        val expected = "Останется 30${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.RETURN, 5_000_000, 2_000_000, AMD, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user returns part of own debt EXPECT remainder hint`() {
        // Prepare
        val expected = "Останется 10${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.RETURN, -3_000_000, 2_000_000, AMD, iOwe = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return pays everything EXPECT settle hint`() {
        // Prepare
        val expected = "Рассчитаетесь"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.RETURN, 5_000_000, 5_000_000, AMD, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN take from a stranger EXPECT the user owes hint`() {
        // Prepare
        val expected = "Станет: вы должны 20${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.TAKE, 0, 2_000_000, AMD, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN give exceeds own debt EXPECT offset hint with the other side`() {
        // Prepare
        val expected = "Взаимозачёт: станет вам должны 20${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.GIVE, -1_000_000, 3_000_000, AMD, iOwe = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no amount typed EXPECT no hint`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.GIVE, 5_000_000, 0, AMD, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit leads to a saldo EXPECT hint with it`() {
        // Prepare
        val expected = "Станет: вы должны 20${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.editHint(-2_000_000, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit leads to zero EXPECT settle hint`() {
        // Prepare
        val expected = "Рассчитаетесь"

        // Do
        val actual = DebtEntryTexts.editHint(0, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user returns in a currency without a debt EXPECT hint that the person will owe`() {
        // Prepare
        val expected = "Станет: вам должны 20${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.RETURN, 0, 2_000_000, AMD, iOwe = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return goes against the debt of the account EXPECT hint with the grown debt`() {
        // Prepare
        val expected = "Станет: вы должны 50${SEP}000$DRAM"

        // Do
        val actual = DebtEntryTexts.hint(DebtEntryKind.RETURN, -3_000_000, 2_000_000, AMD, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }
}
