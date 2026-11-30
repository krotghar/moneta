package app.moneytracker.imports.zenmoney.di

import app.moneytracker.imports.zenmoney.ZenmoneyDiffSource
import app.moneytracker.imports.zenmoney.api.ZenmoneyApiClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import org.koin.core.module.Module
import org.koin.dsl.module

internal val zenmoneyApiModule: Module = module {
    includes(zenmoneyPlatformModule)
    single<ZenmoneyDiffSource> {
        val httpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = ZenmoneyApiClient.REQUEST_TIMEOUT_MILLIS
            }
        }
        ZenmoneyApiClient(httpClient, get())
    }
}
