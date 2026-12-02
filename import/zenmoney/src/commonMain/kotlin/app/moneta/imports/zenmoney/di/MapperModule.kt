package app.moneta.imports.zenmoney.di

import app.moneta.imports.zenmoney.ZenmoneyMapper
import app.moneta.imports.zenmoney.mapper.DefaultZenmoneyMapper
import org.koin.core.module.Module
import org.koin.dsl.module

internal val zenmoneyMapperModule: Module = module {
    single<ZenmoneyMapper> { DefaultZenmoneyMapper() }
}
