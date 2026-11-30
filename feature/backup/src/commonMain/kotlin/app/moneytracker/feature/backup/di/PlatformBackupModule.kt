package app.moneytracker.feature.backup.di

import org.koin.core.module.Module

/** Binds the platform's `BackupPlatform`; Android needs a `Context` binding from the app root. */
internal expect fun platformBackupModule(): Module
