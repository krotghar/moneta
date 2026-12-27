package app.moneta.feature.budget.wide

import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.BudgetRow
import app.moneta.feature.budget.state.BudgetRowKey
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val zero = Money(0, CurrencyCode("AMD"))
private val id = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000091"))
private val envelope = BudgetRow(
    BudgetRowKey.Envelope(id), YearMonth(2026, 12), "Food", null, false, zero, zero, zero, zero, zero, zero, null, emptyList(),
    null, null, false, true, null,
)
private val total = envelope.copy(key = BudgetRowKey.Total, editable = false)
private val openGroup = envelope.copy(key = BudgetRowKey.Group(id), editable = false, collapsed = false)
private val foldedGroup = openGroup.copy(collapsed = true)
private val uncategorized = envelope.copy(key = BudgetRowKey.Uncategorized, editable = false)

private val enter = MtShortcut(Key.Enter)
private val digit = MtShortcut(Key.Five)

class BudgetKeysTest {

    @Test
    fun `WHEN Enter or F2 pressed EXPECT what the current row does`() {
        // Prepare
        val rows = listOf(null, envelope, openGroup, uncategorized, total)
        val expected = listOf(
            BudgetKeyAction.StartEdit, BudgetKeyAction.Edit(""), BudgetKeyAction.ToggleFold, BudgetKeyAction.OpenUncategorized, null,
        )

        // Do
        val actual = rows.map { budgetKey(enter, null, it) } to rows.map { budgetKey(MtShortcut(Key.F2), null, it) }

        // Check
        assertEquals<Pair<List<BudgetKeyAction?>, List<BudgetKeyAction?>>>(expected to expected, actual)
    }

    @Test
    fun `WHEN an amount character typed EXPECT the field on an envelope, nothing without a row and swallowed elsewhere`() {
        // Prepare
        val expected = listOf(
            BudgetKeyAction.Edit("5"), BudgetKeyAction.Edit("+"), BudgetKeyAction.Edit("-"), null,
            BudgetKeyAction.Swallow, BudgetKeyAction.Swallow, BudgetKeyAction.Swallow,
        )

        // Do
        val actual = listOf(
            budgetKey(digit, '5', envelope),
            budgetKey(MtShortcut(Key.Equals, shift = true), '+', envelope),
            budgetKey(MtShortcut(Key.Minus), '-', envelope),
            budgetKey(digit, '5', null),
            budgetKey(digit, '5', openGroup),
            budgetKey(digit, '5', total),
            budgetKey(digit, '5', uncategorized),
        )

        // Check
        assertEquals<List<BudgetKeyAction?>>(expected, actual)
    }

    @Test
    fun `WHEN the current row is gone EXPECT Enter only moving the cursor and an amount character swallowed`() {
        // Prepare
        val expected = listOf(BudgetKeyAction.SelectStart, BudgetKeyAction.SelectStart, BudgetKeyAction.Swallow)

        // Do
        val actual = listOf(
            budgetKey(enter, null, null, gone = true),
            budgetKey(MtShortcut(Key.F2), null, null, gone = true),
            budgetKey(MtShortcut(Key.Five), '5', null, gone = true),
        )

        // Check
        assertEquals<List<BudgetKeyAction?>>(expected, actual)
    }

    @Test
    fun `WHEN arrows left and right pressed EXPECT only a group folded or unfolded`() {
        // Prepare
        val expected = listOf(BudgetKeyAction.ToggleFold, null, null, BudgetKeyAction.ToggleFold, null)

        // Do
        val actual = listOf(
            budgetKey(MtShortcut(Key.DirectionLeft), null, openGroup),
            budgetKey(MtShortcut(Key.DirectionLeft), null, foldedGroup),
            budgetKey(MtShortcut(Key.DirectionRight), null, openGroup),
            budgetKey(MtShortcut(Key.DirectionRight), null, foldedGroup),
            budgetKey(MtShortcut(Key.DirectionLeft), null, envelope),
        )

        // Check
        assertEquals<List<BudgetKeyAction?>>(expected, actual)
    }

    @Test
    fun `WHEN brackets or Ctrl+Z pressed EXPECT the month moved or the edit undone`() {
        // Prepare
        val expected = listOf(BudgetKeyAction.PreviousMonth, BudgetKeyAction.NextMonth, BudgetKeyAction.Undo, null, null)

        // Do
        val actual = listOf(
            budgetKey(MtShortcut(Key.LeftBracket), 'х', envelope),
            budgetKey(MtShortcut(Key.RightBracket), ']', null),
            budgetKey(MtShortcut(Key.Z, command = true), null, envelope),
            budgetKey(MtShortcut(Key.Z, command = true, shift = true), null, envelope),
            budgetKey(MtShortcut(Key.Five, command = true), '5', envelope),
        )

        // Check
        assertEquals<List<BudgetKeyAction?>>(expected, actual)
    }
}
