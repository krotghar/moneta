package app.moneta.feature.update

/** Incremental SHA-256, so a downloaded file is hashed while it is written. */
expect class Sha256Hasher() {
    fun update(bytes: ByteArray, offset: Int, length: Int)

    fun digestHex(): String
}

fun hashMatches(expected: String, actualHex: String): Boolean = expected.trim().equals(actualHex.trim(), ignoreCase = true)
