package app.moneta.app

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.Navigator
import app.moneta.sync.client.SyncScheduler
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.web.runWebSyncTriggers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.core.module.Module

internal actual val platformAppModules: List<Module> = emptyList()

// The analytics and «Ещё» still lead to the import: the browser says where it is instead.
internal actual fun NavGraphBuilder.platformDestinations(navigator: Navigator) {
    composable<ImportRoute> { ImportNotInBrowserScreen(onBack = navigator::navigateBack) }
}

// The sync of a signed-in tab: the same scheduler as on the phone, plus the tab's visibility, «leave the page?» and the
// network coming back.
@Composable
internal actual fun PlatformWork() {
    val scheduler = koinInject<SyncScheduler>()
    val engine = koinInject<SyncEngine>()
    LaunchedEffect(scheduler) {
        launch { scheduler.run() }
        launch { syncWhenOnline(scheduler) }
        runWebSyncTriggers(scheduler, engine)
    }
}

// Without it the edits made offline wait for the next periodic sync.
private suspend fun syncWhenOnline(scheduler: SyncScheduler) {
    val online = Channel<Unit>(Channel.CONFLATED)
    val listener = addOnlineListener { online.trySend(Unit) }
    try {
        for (event in online) scheduler.syncNow()
    } finally {
        removeOnlineListener(listener)
    }
}

private fun addOnlineListener(onOnline: () -> Unit): JsAny =
    js("{ const h = () => onOnline(); window.addEventListener('online', h); return h; }")

private fun removeOnlineListener(listener: JsAny): Unit = js("{ window.removeEventListener('online', listener); }")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportNotInBrowserScreen(onBack: () -> Unit) {
    val colors = MonetaTheme.colors
    Scaffold(
        containerColor = colors.surface,
        topBar = {
            TopAppBar(
                title = { Text("Импорт из Дзен-мани", style = MonetaTheme.typography.headlineSmall) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        MtIcon("arrow_back", contentDescription = "Назад", tint = colors.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
            )
        },
    ) { inner ->
        Text(
            text = "Импорт есть в приложении для Android. Операции появятся здесь после синхронизации.",
            style = MonetaTheme.typography.bodyLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(inner).padding(Spacing.space4),
        )
    }
}
