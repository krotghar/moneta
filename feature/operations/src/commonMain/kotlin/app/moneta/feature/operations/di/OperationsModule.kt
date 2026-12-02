package app.moneta.feature.operations.di

import app.moneta.feature.operations.deletion.di.deletionModule
import app.moneta.feature.operations.entry.di.entryModule
import app.moneta.feature.operations.feed.di.feedModule
import app.moneta.feature.operations.picker.di.pickerModule
import app.moneta.feature.operations.recurring.di.recurringModule
import org.koin.core.module.Module
import org.koin.dsl.module

val operationsModule: Module = module {
    includes(deletionModule, feedModule, entryModule, pickerModule, recurringModule)
}
