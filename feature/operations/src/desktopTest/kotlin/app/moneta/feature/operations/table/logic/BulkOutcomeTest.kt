package app.moneta.feature.operations.table.logic

import kotlin.test.Test
import kotlin.test.assertEquals

class BulkOutcomeTest {

    @Test
    fun `WHEN edits end in different ways EXPECT the text of each`() {
        // Prepare
        val outcomes = listOf(
            BulkOutcome(asked = 11, done = 11, same = 0, skipped = emptyMap()),
            BulkOutcome(asked = 11, done = 9, same = 0, skipped = mapOf(BulkSkip.Transfer to 1, BulkSkip.Income to 2)),
            BulkOutcome(asked = 11, done = 0, same = 0, skipped = mapOf(BulkSkip.Reconciled to 11)),
            BulkOutcome(asked = 11, done = 0, same = 11, skipped = emptyMap()),
            BulkOutcome(asked = 11, done = 7, same = 2, skipped = mapOf(BulkSkip.Reconciled to 2)),
        )
        val expected = listOf(
            "Продукты: 11 операций",
            "Продукты: изменено 9 из 11 · пропущено: 2 дохода, 1 перевод",
            "Ничего не изменено · пропущено: 11 сверено",
            "Ничего не изменилось: у всех уже „Продукты“",
            "Продукты: изменено 7 из 11 · у 2 уже так · пропущено: 2 сверены",
        )

        // Do
        val actual = outcomes.map { it.text("Продукты") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deletions end in different ways EXPECT the text of each`() {
        // Prepare
        val outcomes = listOf(
            BulkOutcome(asked = 11, done = 11, same = 0, skipped = emptyMap()),
            BulkOutcome(asked = 11, done = 9, same = 0, skipped = mapOf(BulkSkip.Planned to 2, BulkSkip.Gone to 0)),
            BulkOutcome(asked = 1, done = 0, same = 0, skipped = mapOf(BulkSkip.Gone to 1)),
        )
        val expected = listOf("Удалено: 11 операций", "Удалено 9 из 11 · пропущено: 2 плановые", "Ничего не удалено · пропущено: 1 уже удалена")

        // Do
        val actual = outcomes.map { it.deletedText() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than fifty or a reconciled one is deleted EXPECT a question`() {
        // Prepare
        val asked = listOf(50 to 0, 51 to 0, 11 to 2, 1 to 1, 61 to 1)
        val expected = listOf(
            null,
            "Удалить 51 операцию?",
            "Удалить 11 операций? Из них 2 сверены.",
            "Удалить 1 операцию? Она сверена.",
            "Удалить 61 операцию? Из них 1 сверена.",
        )

        // Do
        val actual = asked.map { (count, reconciled) -> deleteQuestion(count, reconciled) }

        // Check
        assertEquals(expected, actual)
    }
}
