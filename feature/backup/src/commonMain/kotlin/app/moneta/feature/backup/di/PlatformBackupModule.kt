package app.moneta.feature.backup.di

import app.moneta.feature.backup.settings.FormTab
import org.koin.core.module.Module

/** Binds the platform's `BackupPlatform`; Android needs a `Context` binding from the app root. */
internal expect fun platformBackupModule(): Module

/** The platform shows notifications: «Ещё» has the switch of the daily reminder (7.6). */
internal expect val remindersOnPlatform: Boolean

/** The platform writes and reads backup files: «Ещё» has «Резервная копия». */
internal expect val backupFilesOnPlatform: Boolean

/** The app on this platform has the Zen-money import: «Ещё» has its row. */
internal expect val zenmoneyImportOnPlatform: Boolean

/** The device may approve sign-ins (web version, report site): the server forbids it to a web tab. */
internal expect val signInApprovalOnPlatform: Boolean

/** Takes a place for the report form; called right from the click. */
internal expect fun takeFormTab(): FormTab
