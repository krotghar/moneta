package app.moneytracker.feature.backup.model

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

object BackupFileFormat {
    const val APPLICATION_ID = 0x4D54524B
    const val FORMAT = "money-tracker-backup"
    const val FORMAT_VERSION = 1L
    const val FILE_EXTENSION = "sqlite"
    const val MIME_TYPE = "application/vnd.sqlite3"

    fun defaultFileName(instant: Instant, timeZone: TimeZone): String {
        val local = instant.toLocalDateTime(timeZone)
        val year = local.year.toString().padStart(4, '0')
        val month = (local.month.ordinal + 1).toString().padStart(2, '0')
        val day = local.day.toString().padStart(2, '0')
        val hour = local.hour.toString().padStart(2, '0')
        val minute = local.minute.toString().padStart(2, '0')
        return "money-tracker-backup-$year-$month-$day-$hour$minute.$FILE_EXTENSION"
    }
}
