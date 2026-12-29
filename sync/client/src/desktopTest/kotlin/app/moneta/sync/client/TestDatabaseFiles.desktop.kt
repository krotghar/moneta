package app.moneta.sync.client

import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.DesktopDatabasePlatform
import java.io.File
import java.nio.file.Files

actual class TestDatabaseFiles actual constructor(name: String) {
    private val directory: File = Files.createTempDirectory("moneta-sync-$name").toFile()
    actual val platform: DatabasePlatform = DesktopDatabasePlatform(File(directory, "moneta.db"))

    actual fun delete() {
        directory.deleteRecursively()
    }
}

actual fun testSetting(name: String): String? = System.getProperty(name)
