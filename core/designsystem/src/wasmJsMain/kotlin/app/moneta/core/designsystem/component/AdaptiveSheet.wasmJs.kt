package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties

internal actual fun adaptiveSheetDialogProperties(scrim: Color): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, scrimColor = scrim)

internal actual val adaptiveSheetDrawsScrim: Boolean = false

@Composable
internal actual fun AdaptiveDialogWindow() = Unit
