package app.moneta.app

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import app.moneta.core.navigation.Navigator
import org.koin.core.module.Module

/** Koin modules of the features only this platform's app has. */
internal expect val platformAppModules: List<Module>

/** Destinations of the features only this platform's app has. */
internal expect fun NavGraphBuilder.platformDestinations(navigator: Navigator)

/** Background work only this platform runs while the app is open. */
@Composable
internal expect fun PlatformWork()
