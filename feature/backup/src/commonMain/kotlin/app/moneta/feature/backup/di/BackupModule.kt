package app.moneta.feature.backup.di

import app.moneta.core.model.common.AppUpdates
import app.moneta.core.model.common.ConnectorSignIn
import app.moneta.core.model.common.FamilyMembership
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.common.SyncSummary
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.feature.backup.BackupOperations
import app.moneta.feature.backup.BackupService
import app.moneta.feature.backup.settings.BackupViewModel
import app.moneta.feature.backup.settings.ColorSourcePreference
import app.moneta.feature.backup.settings.FileColorSourcePreference
import app.moneta.feature.backup.settings.FileThemePreference
import app.moneta.feature.backup.settings.ReportForm
import app.moneta.feature.backup.settings.SettingsViewModel
import app.moneta.feature.backup.settings.ThemePreference
import kotlinx.datetime.TimeZone
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val backupModule: Module = module {
    includes(platformBackupModule())
    single<BackupOperations> {
        BackupService(get(), get(), MonetaDatabase.Schema, get(), { TimeZone.currentSystemDefault() })
    }
    single<ThemePreference> { FileThemePreference(get()) }
    single<ColorSourcePreference> { FileColorSourcePreference(get()) }
    viewModel {
        val undo = getOrNull<UndoHistory>()
        BackupViewModel(get(), onRestored = { undo?.clear() }, membership = getOrNull() ?: FamilyMembership.None)
    }
    single { ReportForm(getOrNull() ?: ProblemReports.None) }
    viewModel {
        SettingsViewModel(
            get(), get(), get(), get(), get(), get(), get(), get(), get(),
            getOrNull() ?: AppUpdates.None,
            getOrNull() ?: SyncSummary.None,
            getOrNull() ?: ProblemReports.None,
            defaultAccountPreference = get(),
            reminders = if (remindersOnPlatform) get() else null,
            planner = get(),
            payees = get(),
            backups = get(),
            webSignIn = getOrNull() ?: WebSignIn.None,
            connectorSignIn = getOrNull() ?: ConnectorSignIn.None,
            operations = get(),
            reportForm = get(),
        )
    }
}
