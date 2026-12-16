package app.moneta.feature.backup.di

import app.moneta.feature.backup.platform.BackupPlatform
import app.moneta.feature.backup.platform.DesktopBackupPlatform
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

internal actual fun platformBackupModule(): Module = module {
    single<BackupPlatform> {
        DesktopBackupPlatform(File(System.getProperty("user.home"), ".moneta/backup"))
    }
}

internal actual val remindersOnPlatform: Boolean = false

internal actual val backupFilesOnPlatform: Boolean = true

internal actual val zenmoneyImportOnPlatform: Boolean = true

internal actual val signInApprovalOnPlatform: Boolean = true
