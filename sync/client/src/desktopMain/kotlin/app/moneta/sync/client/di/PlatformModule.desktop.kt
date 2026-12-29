package app.moneta.sync.client.di

import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.DesktopDatabasePlatform
import app.moneta.sync.client.DesktopSyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

/** The token lies next to the database (`moneta.db` → `moneta.sync.token`): instances with `--db=` keep their own. */
internal actual fun syncPlatformModule(): Module = module {
    single<SyncTokenStore> {
        val database = (get<DatabasePlatform>() as DesktopDatabasePlatform).databaseFile.absoluteFile
        DesktopSyncTokenStore(File(database.parentFile, database.nameWithoutExtension + ".sync.token").toPath())
    }
    single<PlatformSync> { PlatformSync { } }
}
