package app.moneta.feature.backup.di

import org.koin.core.module.Module
import org.koin.dsl.module

// No backup or restore in the browser yet.
internal actual fun platformBackupModule(): Module = module { }

internal actual val remindersOnPlatform: Boolean = false
