package app.moneta.server

import app.moneta.server.db.Db
import app.moneta.server.db.query
import kotlin.test.Test
import kotlin.test.assertEquals

class MigrationTest {

    @Test
    fun `WHEN migrating a clean database EXPECT all tables exist`() {
        // Prepare
        val db = Db(TestDatabase.create())
        val expected = listOf(
            "bank_rate", "bug_report", "bug_report_screenshot", "bug_report_video", "device", "family", "invite", "member", "official_rate",
            "sync_change", "sync_clamped", "sync_record",
        )

        // Do
        val actual = db.tx { c ->
            c.query(
                "select table_name from information_schema.tables where table_schema = 'public' and table_name <> 'flyway_schema_history' order by 1",
            ) { it.getString(1) }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN migrating a clean database EXPECT a device without kind is an app`() {
        // Prepare
        val db = Db(TestDatabase.create())

        // Do
        val actual = db.tx { c ->
            c.query("select column_default from information_schema.columns where table_name = 'device' and column_name = 'kind'") {
                it.getString(1)
            }.single()
        }

        // Check
        val expected = "'app'::text"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN migrating twice EXPECT the second run is a no-op`() {
        // Prepare
        val dataSource = TestDatabase.create()

        // Do
        Db.migrate(dataSource)

        // Check
        val actual = Db(dataSource).tx { c -> c.query("select count(*) from flyway_schema_history") { it.getLong(1) }.single() }
        val expected = 4L
        assertEquals(expected, actual)
    }
}
