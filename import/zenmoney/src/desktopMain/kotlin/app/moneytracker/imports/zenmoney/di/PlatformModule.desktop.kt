package app.moneytracker.imports.zenmoney.di

import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.token.DesktopZenmoneyTokenStore
import org.koin.core.module.Module
import org.koin.dsl.module
import java.nio.file.Paths

internal actual val zenmoneyPlatformModule: Module = module {
    single<ZenmoneyTokenStore> {
        DesktopZenmoneyTokenStore(Paths.get(System.getProperty("user.home"), ".money-tracker", "zenmoney.token"))
    }
}
