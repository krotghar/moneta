package app.moneta.imports.zenmoney.di

import app.moneta.imports.zenmoney.ZenmoneyImporter
import app.moneta.imports.zenmoney.importer.DefaultZenmoneyImporter
import org.koin.core.module.Module
import org.koin.dsl.module

internal val zenmoneyImporterModule: Module = module {
    single<ZenmoneyImporter> {
        DefaultZenmoneyImporter(
            mapper = get(),
            accounts = get(),
            categories = get(),
            tags = get(),
            payees = get(),
            recurring = get(),
            operations = get(),
            budget = get(),
            settings = get(),
            ratesLoader = get(),
            clock = get(),
        )
    }
}
