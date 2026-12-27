package app.moneta.core.database

import app.moneta.core.database.internal.OperationJournal
import kotlin.test.Test
import kotlin.test.assertEquals

class OperationJournalTest {
    private val journal = OperationJournal()

    @Test
    fun `WHEN reader comes back with its cursor EXPECT only ids written after it`() {
        // Prepare
        journal.mark("a")
        val cursor = journal.since(null).cursor
        journal.mark("b")
        journal.mark("c")

        // Do
        val actual = journal.since(cursor).ids

        // Check
        val expected = setOf("b", "c")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reader came before the writer finished EXPECT its ids given again`() {
        // Prepare
        val cursor = journal.since(null).cursor
        journal.begin("writer")
        journal.mark("a")
        val early = journal.since(cursor).cursor
        journal.end("writer")

        // Do
        val actual = journal.since(early).ids

        // Check
        val expected = setOf("a")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN writer finished before the reader came EXPECT its ids not given again`() {
        // Prepare
        journal.begin("writer")
        journal.mark("a")
        journal.end("writer")
        val cursor = journal.since(null).cursor

        // Do
        val actual = journal.since(cursor).ids

        // Check
        val expected = emptySet<String>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN written rows are unknown EXPECT everything has to be read`() {
        // Prepare
        val cursor = journal.since(null).cursor
        journal.mark("a")
        journal.mark(null)
        journal.mark("b")

        // Do
        val actual = journal.since(cursor).ids

        // Check
        val expected = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more written than the journal keeps EXPECT everything has to be read`() {
        // Prepare
        val cursor = journal.since(null).cursor
        repeat(10_000) { journal.mark("id $it") }

        // Do
        val actual = journal.since(cursor).ids

        // Check
        val expected = null
        assertEquals(expected, actual)
    }
}
