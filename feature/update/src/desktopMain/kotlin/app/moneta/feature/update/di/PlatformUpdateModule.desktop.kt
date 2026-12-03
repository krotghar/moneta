package app.moneta.feature.update.di

import app.moneta.feature.update.DesktopUpdatePlatform
import app.moneta.feature.update.UpdatePlatform
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun platformUpdateModule(): Module = module {
    single<UpdatePlatform> { DesktopUpdatePlatform() }
}
