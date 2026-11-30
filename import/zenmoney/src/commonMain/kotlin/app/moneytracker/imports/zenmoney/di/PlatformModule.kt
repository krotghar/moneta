package app.moneytracker.imports.zenmoney.di

import org.koin.core.module.Module

/** Platform-specific bindings of the import: the token store. */
internal expect val zenmoneyPlatformModule: Module
