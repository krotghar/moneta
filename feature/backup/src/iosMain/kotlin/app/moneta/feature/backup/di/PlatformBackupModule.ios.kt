package app.moneta.feature.backup.di

import app.moneta.feature.backup.platform.BackupPlatform
import app.moneta.feature.backup.platform.IosBackupPlatform
import app.moneta.feature.backup.settings.FormTab
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

internal actual fun platformBackupModule(): Module = module {
    single<BackupPlatform> {
        IosBackupPlatform(NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String + "/backup")
    }
}

internal actual val remindersOnPlatform: Boolean = false

internal actual val backupFilesOnPlatform: Boolean = true

internal actual val zenmoneyImportOnPlatform: Boolean = false

internal actual val signInApprovalOnPlatform: Boolean = true

internal actual fun takeFormTab(): FormTab = FormTab.NotNeeded
