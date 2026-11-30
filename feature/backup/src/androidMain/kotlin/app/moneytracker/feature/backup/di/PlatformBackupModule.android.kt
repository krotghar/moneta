package app.moneytracker.feature.backup.di

import android.content.Context
import app.moneytracker.feature.backup.platform.AndroidBackupPlatform
import app.moneytracker.feature.backup.platform.BackupPlatform
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun platformBackupModule(): Module = module {
    single<BackupPlatform> { AndroidBackupPlatform(get<Context>().applicationContext) }
}
