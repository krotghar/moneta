package app.moneytracker.feature.backup

import app.moneytracker.feature.backup.internal.SqliteHeader
import kotlin.test.Test
import kotlin.test.assertEquals

private const val MAGIC = "SQLite format 3\u0000"

private fun headerBytes(size: Int, magic: String, userVersion: Int, applicationId: Int): ByteArray {
    val bytes = ByteArray(size)
    magic.forEachIndexed { i, c -> bytes[i] = c.code.toByte() }
    if (size >= 72) {
        for (i in 0..3) {
            bytes[60 + i] = (userVersion ushr (24 - 8 * i)).toByte()
            bytes[68 + i] = (applicationId ushr (24 - 8 * i)).toByte()
        }
    }
    return bytes
}

private val validHeader = headerBytes(100, MAGIC, userVersion = 7, applicationId = 0x4D54524B)
private val highBitVersionHeader = headerBytes(100, MAGIC, userVersion = -1, applicationId = 0)
private val foreignMagicHeader = headerBytes(100, "Not a database!!\u0000", userVersion = 7, applicationId = 0)
private val shortHeader = headerBytes(99, MAGIC, userVersion = 7, applicationId = 0)

class SqliteHeaderTest {

    @Test
    fun `WHEN header has sqlite magic EXPECT user version and application id parsed`() {
        // Prepare
        val expected = SqliteHeader(userVersion = 7, applicationId = 0x4D54524B)

        // Do
        val actual = SqliteHeader.parse(validHeader)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN user version has high bit set EXPECT unsigned value`() {
        // Prepare
        val expected = 4294967295L

        // Do
        val actual = SqliteHeader.parse(highBitVersionHeader)?.userVersion

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN magic differs EXPECT null`() {
        // Prepare
        val expected: SqliteHeader? = null

        // Do
        val actual = SqliteHeader.parse(foreignMagicHeader)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fewer than 100 bytes EXPECT null`() {
        // Prepare
        val expected: SqliteHeader? = null

        // Do
        val actual = SqliteHeader.parse(shortHeader)

        // Check
        assertEquals(expected, actual)
    }
}
