package app.moneta.app.palette

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.mtLayerOpening
import app.moneta.feature.backup.settings.ThemeMode
import app.moneta.feature.backup.settings.ThemePreference
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** The quick jump and the list of shortcuts over the shell. */
@Composable
internal fun ShellOverlays(state: ShellOverlayState, actions: ShellActions) {
    // The window narrowed or the shell went away: nothing comes back by itself later.
    DisposableEffect(state) { onDispose { state.close() } }
    val guard = LocalLeaveGuard.current
    val theme = koinInject<ThemePreference>()
    val mode by remember(theme) { theme.observe() }.collectAsState(theme.cached() ?: ThemeMode.System)
    val dark = mode == ThemeMode.Dark || mode == ThemeMode.System && isSystemInDarkTheme()
    // Outlives the quick jump, which is gone before its choice runs.
    val scope = rememberCoroutineScope()

    fun pick(target: PaletteTarget) {
        when (target) {
            PaletteTarget.NewOperation -> actions.newOperation()
            PaletteTarget.Theme -> scope.launch { theme.set(if (dark) ThemeMode.Light else ThemeMode.Dark) }
            PaletteTarget.Help -> {
                mtLayerOpening()
                state.show(ShellOverlay.Help)
            }
            PaletteTarget.Report -> actions.report()
            is PaletteTarget.Root -> {
                // The shell has no move to a root: the first call shows the section, the second takes off what is above.
                // Inside `leave` neither asks again.
                val move = {
                    actions.section(target.section)
                    actions.section(target.section)
                }
                if (guard == null) move() else guard.leave(move)
            }
            is PaletteTarget.Open -> actions.open(target.section, target.route)
            is PaletteTarget.More -> actions.more(target.tab)
            is PaletteTarget.Account -> target.open()
        }
    }

    when (state.shown) {
        ShellOverlay.Palette -> QuickJump(actions, onDismiss = state::close, onPick = ::pick)
        ShellOverlay.Help -> KeySheet(onDismiss = state::close)
        null -> Unit
    }
}
