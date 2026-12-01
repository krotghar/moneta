package app.moneytracker.feature.budget.state

import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000033"))
private fun amd(minor: Long) = Money(minor, AMD)

/** 500 typed over the base 0 after an earlier draft 100, written and waiting. */
private val written500 = mapOf(food to Draft(amd(500), setOf(amd(0), amd(100)), written = true))

class AllocateDraftsTest {

    @Test
    fun `WHEN snapshot still shows the value before typing EXPECT written draft kept`() {
        // Prepare
        val expected = written500

        // Do
        val actual = AllocateDrafts.reconcile(written500, mapOf(food to amd(0)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN snapshot shows an earlier draft EXPECT written draft kept`() {
        // Prepare
        val expected = written500

        // Do
        val actual = AllocateDrafts.reconcile(written500, mapOf(food to amd(100)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN snapshot shows the draft value EXPECT written draft dropped`() {
        // Prepare
        val expected = emptyMap<CategoryId, Draft>()

        // Do
        val actual = AllocateDrafts.reconcile(written500, mapOf(food to amd(500)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN snapshot shows a value nobody typed EXPECT written draft dropped`() {
        // Prepare
        val expected = emptyMap<CategoryId, Draft>()

        // Do
        val actual = AllocateDrafts.reconcile(written500, mapOf(food to amd(900)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft is not written yet EXPECT it kept whatever the snapshot shows`() {
        // Prepare
        val pending = mapOf(food to Draft(amd(500), setOf(amd(0))))
        val expected = pending

        // Do
        val actual = AllocateDrafts.reconcile(pending, mapOf(food to amd(900)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN value typed over a written draft EXPECT earlier values remembered`() {
        // Prepare
        val expected = mapOf(food to Draft(amd(600), setOf(amd(0), amd(100), amd(500))))

        // Do
        val actual = AllocateDrafts.put(written500, food, amd(600), amd(0))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN value typed with no draft EXPECT draft remembering the shown value`() {
        // Prepare
        val expected = mapOf(food to Draft(amd(500), setOf(amd(0))))

        // Do
        val actual = AllocateDrafts.put(emptyMap(), food, amd(500), amd(0))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN value typed, written and snapshot shows the base EXPECT draft stays`() {
        // Prepare
        val expected = mapOf(food to Draft(amd(500), setOf(amd(0)), written = true))

        // Do
        val typed = AllocateDrafts.put(emptyMap(), food, amd(500), amd(0))
        val actual = AllocateDrafts.reconcile(AllocateDrafts.markWritten(typed, food, amd(500)), mapOf(food to amd(0)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another value is current at write confirmation EXPECT draft not marked`() {
        // Prepare
        val typed = mapOf(food to Draft(amd(600), setOf(amd(0), amd(500))))
        val expected = typed

        // Do
        val actual = AllocateDrafts.markWritten(typed, food, amd(500))

        // Check
        assertEquals(expected, actual)
    }
}
