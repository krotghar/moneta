package app.moneytracker.feature.backup.di

import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.feature.backup.BackupOperations
import app.moneytracker.feature.backup.BackupService
import app.moneytracker.feature.backup.settings.BackupViewModel
import kotlinx.datetime.TimeZone
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val backupModule: Module = module {
    includes(platformBackupModule())
    single<BackupOperations> {
        BackupService(get(), get(), MoneyTrackerDatabase.Schema, get(), { TimeZone.currentSystemDefault() })
    }
    viewModel { BackupViewModel(get()) }
}
