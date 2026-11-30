package app.moneytracker.imports.zenmoney.di

import app.moneytracker.imports.zenmoney.ZenmoneyMapper
import app.moneytracker.imports.zenmoney.mapper.DefaultZenmoneyMapper
import org.koin.core.module.Module
import org.koin.dsl.module

internal val zenmoneyMapperModule: Module = module {
    single<ZenmoneyMapper> { DefaultZenmoneyMapper() }
}
