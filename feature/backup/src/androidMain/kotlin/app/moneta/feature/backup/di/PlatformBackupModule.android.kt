package app.moneta.feature.backup.di

import android.content.Context
import app.moneta.feature.backup.platform.AndroidBackupPlatform
import app.moneta.feature.backup.platform.BackupPlatform
import app.moneta.feature.backup.settings.FormTab
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun platformBackupModule(): Module = module {
    single<BackupPlatform> { AndroidBackupPlatform(get<Context>().applicationContext) }
}

internal actual val remindersOnPlatform: Boolean = true

internal actual val backupFilesOnPlatform: Boolean = true

internal actual val zenmoneyImportOnPlatform: Boolean = true

internal actual val signInApprovalOnPlatform: Boolean = true

internal actual fun takeFormTab(): FormTab = FormTab.NotNeeded
