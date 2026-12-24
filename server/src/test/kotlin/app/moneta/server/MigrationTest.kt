package app.moneta.server

import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.db.update
import org.flywaydb.core.Flyway
import org.postgresql.util.PSQLException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MigrationTest {

    @Test
    fun `WHEN migrating a clean database EXPECT all tables exist`() {
        // Prepare
        val db = Db(TestDatabase.create())
        val expected = listOf(
            "bank_rate", "bug_report", "bug_report_screenshot", "bug_report_video", "device", "family", "invite", "member",
            "oauth_client", "oauth_code", "oauth_token", "official_rate", "sync_change", "sync_clamped", "sync_record",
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
    fun `WHEN an ai device is inserted with a sync token EXPECT the database refuses it`() {
        // Prepare
        val db = Db(TestDatabase.create())
        val family = UUID.randomUUID()
        val member = UUID.randomUUID()
        db.tx { c ->
            c.update("insert into family (id, name, created_at) values (?, 'F', now())", family)
            c.update("insert into member (id, family_id, name, role, created_at) values (?, ?, 'M', 'OWNER', now())", member, family)
        }

        // Do
        val actual = assertFailsWith<PSQLException> {
            db.tx { c ->
                c.update(
                    """insert into device (id, family_id, member_id, name, token_hash, created_at, kind, approved_by)
                       values (?, ?, ?, 'D', ?, now(), 'ai', ?)""",
                    UUID.randomUUID(), family, member, byteArrayOf(1), UUID.randomUUID(),
                )
            }
        }.serverErrorMessage?.constraint

        // Check
        val expected = "device_token_hash_check"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a V4 database with an app and a web device is migrated EXPECT both kept and an ai device allowed`() {
        // Prepare
        val dataSource = TestDatabase.createEmpty()
        Flyway.configure().dataSource(dataSource).target("4").load().migrate()
        val db = Db(dataSource)
        val family = UUID.randomUUID()
        val member = UUID.randomUUID()
        val phone = UUID.randomUUID()
        fun insert(id: UUID, name: String, tokenHash: ByteArray, kind: String) = db.tx { c ->
            c.update(
                "insert into device (id, family_id, member_id, name, token_hash, created_at, kind) values (?, ?, ?, ?, ?, now(), ?)",
                id, family, member, name, tokenHash, kind,
            )
        }
        db.tx { c ->
            c.update("insert into family (id, name, created_at) values (?, 'F', now())", family)
            c.update("insert into member (id, family_id, name, role, created_at) values (?, ?, 'M', 'OWNER', now())", member, family)
        }
        insert(phone, "Phone", byteArrayOf(1), "app")
        insert(UUID.randomUUID(), "Tab", byteArrayOf(2), "web")

        // Do
        Db.migrate(dataSource)
        db.tx { c ->
            c.update(
                """insert into device (id, family_id, member_id, name, created_at, kind, approved_by)
                   values (?, ?, ?, 'Claude', now(), 'ai', ?)""",
                UUID.randomUUID(), family, member, phone,
            )
        }
        val actual = db.tx { c ->
            c.query("select name, kind, token_hash, approved_by from device order by name") {
                listOf(it.getString(1), it.getString(2), it.getBytes(3)?.toList(), it.getObject(4))
            }
        }

        // Check
        val expected = listOf(
            listOf("Claude", "ai", null, phone), listOf("Phone", "app", listOf<Byte>(1), null), listOf("Tab", "web", listOf<Byte>(2), null),
        )
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN approved_by does not fit the kind of the device EXPECT the database refuses it`() {
        // Prepare
        val db = Db(TestDatabase.create())
        val family = UUID.randomUUID()
        val member = UUID.randomUUID()
        val phone = UUID.randomUUID()
        val insert = """insert into device (id, family_id, member_id, name, token_hash, created_at, kind, approved_by)
            values (?, ?, ?, 'D', ?, now(), ?, ?)"""
        db.tx { c ->
            c.update("insert into family (id, name, created_at) values (?, 'F', now())", family)
            c.update("insert into member (id, family_id, name, role, created_at) values (?, ?, 'M', 'OWNER', now())", member, family)
            c.update(insert, phone, family, member, byteArrayOf(1), "app", null)
        }

        // Do
        val actual = listOf(Triple(null, "ai", null), Triple(byteArrayOf(2), "app", phone), Triple(byteArrayOf(3), "web", phone))
            .map { (tokenHash, kind, approvedBy) ->
                assertFailsWith<PSQLException> {
                    db.tx { c -> c.update(insert, UUID.randomUUID(), family, member, tokenHash, kind, approvedBy) }
                }.serverErrorMessage?.constraint
            }

        // Check
        val expected = List<String?>(3) { "device_approved_by_check" }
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
        val expected = 5L
        assertEquals(expected, actual)
    }
}
