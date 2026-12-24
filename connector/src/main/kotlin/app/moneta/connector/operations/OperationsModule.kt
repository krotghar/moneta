package app.moneta.connector.operations

import org.koin.core.module.Module
import org.koin.dsl.module

/** Сервисы инструментов операций (A3). Каждый раз новый `Module`: в общем Koin хранил бы синглтон одной семьи. */
internal fun newOperationsModule(): Module = module {}
