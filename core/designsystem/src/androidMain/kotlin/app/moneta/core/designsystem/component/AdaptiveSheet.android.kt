package app.moneta.core.designsystem.component

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

internal actual fun adaptiveSheetDialogProperties(scrim: Color): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

internal actual val adaptiveSheetDrawsScrim: Boolean = true

@Composable
internal actual fun AdaptiveDialogWindow() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect { window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
}
