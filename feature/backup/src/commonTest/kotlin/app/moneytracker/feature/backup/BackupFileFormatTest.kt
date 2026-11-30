package app.moneytracker.feature.backup

import app.moneytracker.feature.backup.model.BackupFileFormat
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val earlyMorningUtc = Instant.parse("2026-03-05T06:07:00Z")
private val lateEveningUtc = Instant.parse("2026-12-31T22:30:00Z")
private val yerevan = TimeZone.of("Asia/Yerevan")

class BackupFileFormatTest {

    @Test
    fun `WHEN default file name built EXPECT local date and time with zero padding`() {
        // Prepare
        val expected = "money-tracker-backup-2026-03-05-1007.sqlite"

        // Do
        val actual = BackupFileFormat.defaultFileName(earlyMorningUtc, yerevan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN default file name built near midnight UTC EXPECT local date of time zone`() {
        // Prepare
        val expected = "money-tracker-backup-2027-01-01-0230.sqlite"

        // Do
        val actual = BackupFileFormat.defaultFileName(lateEveningUtc, yerevan)

        // Check
        assertEquals(expected, actual)
    }
}
