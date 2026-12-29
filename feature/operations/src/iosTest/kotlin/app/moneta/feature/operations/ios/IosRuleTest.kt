package app.moneta.feature.operations.ios

import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RuleField
import app.moneta.feature.operations.recurring.RuleFormData
import app.moneta.feature.operations.recurring.TypedText
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class IosRuleTest {
    private val today = LocalDate(2026, 12, 29)

    private fun ready(typed: Map<RuleField, TypedText>) = RecurringFormUiState.Ready(
        form = RecurringFormState.new(today, accountId = null).copy(amount = AmountExpression.ofMinor(2_500_000, 2)),
        data = RuleFormData(emptyList(), emptyList(), emptyList()),
        isEdit = true,
        title = "Аренда",
        today = today,
        keypadVisible = false,
        dirty = false,
        typed = typed,
    )

    @Test
    fun `the stored amount comes to the field without gaps`() {
        assertEquals("25000", ready(emptyMap()).amount(RuleField.Amount))
    }

    @Test
    fun `the typed amount stays as typed`() {
        assertEquals("2 5", ready(mapOf(RuleField.Amount to TypedText("2 5", false))).amount(RuleField.Amount))
    }
}
