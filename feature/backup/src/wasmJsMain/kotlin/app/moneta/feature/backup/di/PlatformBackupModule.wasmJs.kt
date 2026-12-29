package app.moneta.feature.backup.di

import app.moneta.feature.backup.platform.BackupPlatform
import app.moneta.feature.backup.platform.WebBackupPlatform
import app.moneta.feature.backup.platform.BrowserFormTab
import app.moneta.feature.backup.platform.openBlankTab
import app.moneta.feature.backup.settings.FormTab
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun platformBackupModule(): Module = module {
    single<BackupPlatform> { WebBackupPlatform() }
}

internal actual val remindersOnPlatform: Boolean = false

internal actual val backupFilesOnPlatform: Boolean = false

internal actual val zenmoneyImportOnPlatform: Boolean = false

internal actual val signInApprovalOnPlatform: Boolean = false

internal actual fun takeFormTab(): FormTab = openBlankTab()?.let(::BrowserFormTab) ?: FormTab.Blocked
