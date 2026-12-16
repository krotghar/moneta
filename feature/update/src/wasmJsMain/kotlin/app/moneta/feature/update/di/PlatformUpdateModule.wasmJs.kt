package app.moneta.feature.update.di

import app.moneta.feature.update.UpdatePlatform
import app.moneta.feature.update.WebUpdatePlatform
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun platformUpdateModule(): Module = module {
    single<UpdatePlatform> { WebUpdatePlatform() }
}
