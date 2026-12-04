package app.moneta.feature.widgets.di

import android.content.Context
import app.moneta.feature.widgets.WidgetRefreshObserver
import org.koin.core.module.Module
import org.koin.dsl.module

val widgetsModule: Module = module {
    single(createdAtStart = true) { WidgetRefreshObserver(get<Context>(), get(), get(), get(), get()) }
}
