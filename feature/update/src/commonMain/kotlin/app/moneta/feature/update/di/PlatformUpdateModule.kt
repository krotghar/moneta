package app.moneta.feature.update.di

import org.koin.core.module.Module

/** Binds the platform's `UpdatePlatform`; Android needs a `Context` binding from the app root. */
internal expect fun platformUpdateModule(): Module
