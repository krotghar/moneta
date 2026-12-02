package app.moneta.sync.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class DesktopSyncTokenStore(private val file: Path) : SyncTokenStore {

    override suspend fun read(): String? = withContext(Dispatchers.IO) {
        if (!Files.exists(file)) return@withContext null
        val text = Files.readString(file).trim()
        if (text.isEmpty()) null else text
    }

    override suspend fun save(token: String) = withContext(Dispatchers.IO) {
        file.parent?.let { Files.createDirectories(it) }
        Files.deleteIfExists(file)
        if (file.fileSystem.supportedFileAttributeViews().contains("posix")) {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        } else {
            Files.createFile(file)
        }
        Files.writeString(file, token)
        Unit
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        Files.deleteIfExists(file)
        Unit
    }
}
