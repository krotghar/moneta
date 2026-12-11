package app.moneta.feature.categories.ui

import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.categories.logic.PayeeRowUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private fun row(name: String, operations: Int, rules: Int) =
    PayeeRowUi(PayeeId(Uuid.fromLongs(9, name.length.toLong())), name, "", operations, rules, null)

class MergeConsequenceTest {

    @Test
    fun `WHEN counts differ EXPECT the verb agreeing with them`() {
        // Prepare
        val into = row("Ереван Сити", 3, 0)
        val expected = listOf(
            "1 операция перейдёт к «Ереван Сити», «Yerevan» удалится. Отменить нельзя.",
            "5 операций перейдут к «Ереван Сити», «Yerevan» удалится. Отменить нельзя.",
            "1 операция и 1 регулярный платёж перейдут к «Ереван Сити», «Yerevan» удалится. Отменить нельзя.",
        )

        // Do
        val actual = listOf(row("Yerevan", 1, 0), row("Yerevan", 5, 0), row("Yerevan", 1, 1)).map { mergeConsequence(it, into) }

        // Check
        assertEquals(expected, actual)
    }
}
