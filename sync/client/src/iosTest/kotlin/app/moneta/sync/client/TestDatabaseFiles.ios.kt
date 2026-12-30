package app.moneta.sync.client

import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.IosDatabasePlatform
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

@OptIn(ExperimentalForeignApi::class)
actual class TestDatabaseFiles actual constructor(name: String) {
    private val directory = NSTemporaryDirectory() + "moneta-sync-$name-" + NSUUID().UUIDString

    actual val platform: DatabasePlatform = IosDatabasePlatform(directory)

    actual fun delete() {
        NSFileManager.defaultManager.removeItemAtPath(directory, error = null)
    }
}

actual fun testSetting(name: String): String? = NSProcessInfo.processInfo.environment[name] as String?
