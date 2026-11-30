package app.moneytracker.imports.zenmoney.token

import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class DesktopZenmoneyTokenStore(private val file: Path) : ZenmoneyTokenStore {

    override suspend fun read(): ZenmoneyToken? = withContext(Dispatchers.IO) {
        if (!Files.exists(file)) return@withContext null
        val text = Files.readString(file).trim()
        if (text.isEmpty()) null else ZenmoneyToken(text)
    }

    override suspend fun save(token: ZenmoneyToken) = withContext(Dispatchers.IO) {
        file.parent?.let { Files.createDirectories(it) }
        Files.deleteIfExists(file)
        if (file.fileSystem.supportedFileAttributeViews().contains("posix")) {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        } else {
            Files.createFile(file)
        }
        Files.writeString(file, token.value)
        Unit
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        Files.deleteIfExists(file)
        Unit
    }
}
