package app.moneta.connector.budget

import org.koin.core.module.Module
import org.koin.dsl.module

/** Сервисы инструментов бюджета, категорий и целей (A4). Каждый раз новый `Module`: в общем Koin хранил бы синглтон одной семьи. */
internal fun newBudgetToolsModule(): Module = module {}
