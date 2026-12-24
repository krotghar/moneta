package app.moneta.connector.recurring

import org.koin.core.module.Module
import org.koin.dsl.module

/** Сервисы инструментов повторов и аналитики (A5). Каждый раз новый `Module`: в общем Koin хранил бы синглтон одной семьи. */
internal fun newRecurringModule(): Module = module {}
