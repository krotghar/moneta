package app.moneytracker.feature.backup.di

import app.moneytracker.feature.backup.platform.BackupPlatform
import app.moneytracker.feature.backup.platform.DesktopBackupPlatform
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

internal actual fun platformBackupModule(): Module = module {
    single<BackupPlatform> {
        DesktopBackupPlatform(File(System.getProperty("user.home"), ".money-tracker/backup"))
    }
}
