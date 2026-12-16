package app.moneta.core.database

import app.cash.sqldelight.Query
import app.cash.sqldelight.db.QueryResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SqlJsDriverTest {
    @Test
    fun longAtTheExactRangeBoundsComesBackUnchanged() = runTest {
        val driver = openWithTable()
        val bounds = listOf(9_007_199_254_740_991L, -9_007_199_254_740_991L, 0L)

        bounds.forEach { insert(driver, it) }

        assertEquals(bounds, selectLongs(driver))
    }

    @Test
    fun longBeyondTheExactRangeIsRefused() = runTest {
        val driver = openWithTable()

        assertFailsWith<Throwable> { insert(driver, 9_007_199_254_740_992L) }
    }

    @Test
    fun longBindsAsANumber() = runTest {
        val driver = openWithTable()
        insert(driver, 0L)

        val matched = driver.executeQuery(null, "SELECT count(*) FROM t WHERE i = ?", { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0))
        }, 1) { bindLong(0, 0L) }.value

        assertEquals(1L, matched)
    }

    @Test
    fun nullOfEveryKindComesBackAsNull() = runTest {
        val driver = openWithTable()
        driver.execute(null, "INSERT INTO t (i, r, s) VALUES (?, ?, ?)", 3) {
            bindLong(0, null)
            bindDouble(1, null)
            bindString(2, null)
        }

        val row = driver.executeQuery(null, "SELECT i, r, s FROM t", { cursor ->
            cursor.next()
            QueryResult.Value(Triple(cursor.getLong(0), cursor.getDouble(1), cursor.getString(2)))
        }, 0).value

        assertEquals(Triple(null, null, null), row)
    }

    @Test
    fun booleanDoubleAndStringComeBackUnchanged() = runTest {
        val driver = openWithTable()
        driver.execute(null, "INSERT INTO t (i, r, s) VALUES (?, ?, ?)", 3) {
            bindBoolean(0, true)
            bindDouble(1, 12.5)
            bindString(2, "Ереван")
        }

        val row = driver.executeQuery(null, "SELECT i, r, s FROM t", { cursor ->
            cursor.next()
            QueryResult.Value(Triple(cursor.getBoolean(0), cursor.getDouble(1), cursor.getString(2)))
        }, 0).value

        assertEquals(Triple(true, 12.5, "Ереван"), row)
    }

    @Test
    fun failedInnerTransactionRollsBackTheOuterOne() = runTest {
        val driver = openWithTable()
        val database = MonetaDatabase(driver)

        runCatching {
            database.transaction {
                insert(driver, 1L)
                database.transaction {
                    insert(driver, 2L)
                    error("inner failure")
                }
            }
        }

        assertEquals(emptyList(), selectLongs(driver))
    }

    @Test
    fun nestedTransactionsCommitWithTheOuterOne() = runTest {
        val driver = openWithTable()
        val database = MonetaDatabase(driver)

        database.transaction {
            insert(driver, 1L)
            database.transaction { insert(driver, 2L) }
        }

        assertEquals(listOf(1L, 2L), selectLongs(driver))
    }

    @Test
    fun listenerHearsItsKeyUntilRemoved() = runTest {
        val driver = openWithTable()
        var heard = 0
        val listener = Query.Listener { heard++ }
        driver.addListener("t", listener = listener)

        driver.notifyListeners("t", "other")
        driver.removeListener("t", listener = listener)
        driver.notifyListeners("t")

        assertEquals(1, heard)
    }

    private suspend fun openWithTable(): SqlJsDriver = SqlJsDriver.open().also {
        it.execute(null, "CREATE TABLE t (i INTEGER, r REAL, s TEXT)", 0)
    }

    private fun insert(driver: SqlJsDriver, value: Long) {
        driver.execute(null, "INSERT INTO t (i) VALUES (?)", 1) { bindLong(0, value) }
    }

    private fun selectLongs(driver: SqlJsDriver): List<Long?> =
        driver.executeQuery(null, "SELECT i FROM t ORDER BY rowid", { cursor ->
            val values = mutableListOf<Long?>()
            while (cursor.next().value) values += cursor.getLong(0)
            QueryResult.Value(values)
        }, 0).value
}
