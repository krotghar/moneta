package app.moneytracker.imports.zenmoney.di

import android.content.Context
import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.token.AndroidZenmoneyTokenStore
import org.koin.core.module.Module
import org.koin.dsl.module

// Expects android.content.Context to be provided by the application module.
internal actual val zenmoneyPlatformModule: Module = module {
    single<ZenmoneyTokenStore> { AndroidZenmoneyTokenStore(get<Context>()) }
}
