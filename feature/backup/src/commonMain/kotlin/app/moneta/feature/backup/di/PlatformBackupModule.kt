package app.moneta.feature.backup.di

import org.koin.core.module.Module

/** Binds the platform's `BackupPlatform`; Android needs a `Context` binding from the app root. */
internal expect fun platformBackupModule(): Module

/** The platform shows notifications: «Ещё» has the switch of the daily reminder (7.6). */
internal expect val remindersOnPlatform: Boolean
