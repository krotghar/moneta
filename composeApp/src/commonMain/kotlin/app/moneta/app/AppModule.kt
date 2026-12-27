package app.moneta.app

import app.moneta.app.navigation.FamilyScope
import app.moneta.core.designsystem.undo.UndoHistory
import org.koin.dsl.module

val appModule = module {
    single { UndoHistory() }
    single { FamilyScope(get(), get(), get()) }
}
