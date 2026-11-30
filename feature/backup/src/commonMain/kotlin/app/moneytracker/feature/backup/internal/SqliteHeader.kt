package app.moneytracker.feature.backup.internal

internal data class SqliteHeader(val userVersion: Long, val applicationId: Int) {
    companion object {
        const val SIZE = 100
        private const val USER_VERSION_OFFSET = 60
        private const val APPLICATION_ID_OFFSET = 68
        private const val MAGIC = "SQLite format 3\u0000"

        fun parse(bytes: ByteArray): SqliteHeader? {
            if (bytes.size < SIZE) return null
            for (i in MAGIC.indices) {
                if (bytes[i].toInt() != MAGIC[i].code) return null
            }
            return SqliteHeader(
                userVersion = readInt(bytes, USER_VERSION_OFFSET).toLong() and 0xFFFFFFFFL,
                applicationId = readInt(bytes, APPLICATION_ID_OFFSET),
            )
        }

        private fun readInt(bytes: ByteArray, offset: Int): Int =
            ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
    }
}
