package app.moneta.feature.widgets.ios

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDataWritingAtomic
import platform.Foundation.NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.writeToURL

/**
 * `widgets/snapshot.json` in the [shared] folder of the app and its widgets, beside the folder of the database. As the database, it is out
 * of the backups and opens after the first unlock.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class WidgetFile(shared: String) {
    private val folder = NSURL.fileURLWithPath("$shared/widgets", isDirectory = true)
    val path: String = "$shared/widgets/snapshot.json"

    /** Replaces the file at once: a widget reads either the old one or the new one. `false` — it could not. */
    fun write(text: String): Boolean {
        if (!NSFileManager.defaultManager.createDirectoryAtURL(folder, withIntermediateDirectories = true, attributes = null, error = null)) return false
        folder.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        val data = NSString.create(string = text).dataUsingEncoding(NSUTF8StringEncoding) ?: return false
        return data.writeToURL(NSURL.fileURLWithPath(path), NSDataWritingAtomic or NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication, null)
    }
}
