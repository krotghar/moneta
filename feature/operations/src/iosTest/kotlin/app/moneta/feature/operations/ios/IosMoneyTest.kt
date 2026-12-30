package app.moneta.feature.operations.ios

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.ConversionSource
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.EntryDraft
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class IosMoneyTest {
    private val amd = CurrencyCode("AMD")

    @Test
    fun `a plain amount is ready and has no sum`() {
        val typed = typedAmount(AmountExpression(listOf("1234567")).display, amd)

        assertTrue(typed.ready)
        assertNull(typed.sum)
    }

    @Test
    fun `an expression shows its sum`() {
        val typed = typedAmount("3 000 \u2212 500,50", amd)

        assertTrue(typed.ready)
        assertEquals("= 2\u2006\u2060499,50\u00A0֏", typed.sum)
    }

    @Test
    fun `nothing typed and no account are not ready`() {
        assertFalse(typedAmount("0", amd).ready)
        assertFalse(typedAmount("", amd).ready)
        assertFalse(typedAmount("100", null).ready)
    }

    @Test
    fun `a repeated foreign purchase asks for the rate of its new day`() {
        val today = LocalDate(2026, 12, 29)
        val old = EntryDraft.empty(LocalDate(2026, 11, 1), AccountId(Uuid.random()), null).copy(
            amount = AmountExpression(listOf("20")),
            currency = CurrencyCode("USD"),
            toAmount = AmountExpression(listOf("7800")),
            accountAmountManual = true,
            conversionSource = ConversionSource.IMPORT,
            pristine = true,
        )

        val repeated = old.repeated(today, accounts = emptyList())

        assertEquals(today, repeated.date)
        assertEquals(AmountExpression(listOf("20")), repeated.amount)
        assertEquals(AmountExpression(), repeated.toAmount)
        assertFalse(repeated.accountAmountManual)
        assertNull(repeated.conversionSource)
        assertNull(repeated.accountId)
    }
}
