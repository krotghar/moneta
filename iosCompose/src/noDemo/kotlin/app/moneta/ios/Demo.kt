package app.moneta.ios

import org.koin.core.Koin
import org.koin.core.module.Module

internal val demoModules: List<Module> = emptyList()

internal suspend fun fillDemo(koin: Koin) = Unit

/** The database of the app, inside of the folder it shares with its widgets. */
internal fun databaseDirectory(shared: String): String = "$shared/databases"
