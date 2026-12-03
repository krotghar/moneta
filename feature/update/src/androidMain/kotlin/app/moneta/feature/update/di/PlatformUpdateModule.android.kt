package app.moneta.feature.update.di

import android.content.Context
import app.moneta.feature.update.AndroidUpdatePlatform
import app.moneta.feature.update.UpdatePlatform
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun platformUpdateModule(): Module = module {
    single<UpdatePlatform> { AndroidUpdatePlatform(get<Context>().applicationContext) }
}
