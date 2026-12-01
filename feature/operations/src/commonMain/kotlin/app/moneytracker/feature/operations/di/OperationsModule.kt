package app.moneytracker.feature.operations.di

import app.moneytracker.feature.operations.deletion.di.deletionModule
import app.moneytracker.feature.operations.entry.di.entryModule
import app.moneytracker.feature.operations.feed.di.feedModule
import app.moneytracker.feature.operations.picker.di.pickerModule
import org.koin.core.module.Module
import org.koin.dsl.module

val operationsModule: Module = module {
    includes(deletionModule, feedModule, entryModule, pickerModule)
}
