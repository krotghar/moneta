package app.moneta.core.database

import app.moneta.core.database.internal.LocalAuthorProvider
import app.moneta.core.model.common.AuthorId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val storedAuthor = Uuid.parse("00000000-0000-0000-0000-00000000bbbb")
private val ignoredAuthor = Uuid.parse("00000000-0000-0000-0000-00000000cccc")

class LocalAuthorProviderTest {
    private val ids = ArrayDeque(listOf(storedAuthor, ignoredAuthor))
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN two providers share one database EXPECT same author id`() {
        // Prepare
        val expected = AuthorId(storedAuthor)
        val first = LocalAuthorProvider(database) { ids.removeFirst() }
        val second = LocalAuthorProvider(database) { ids.removeFirst() }

        // Do
        first.currentAuthorId()
        val actual = second.currentAuthorId()

        // Check
        assertEquals(expected, actual)
    }
}
