package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties

internal actual val platformTouchInput: Boolean = true

internal actual val platformFieldEscapeLost: Boolean = false

internal actual fun adaptiveSheetDialogProperties(scrim: Color): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, scrimColor = scrim)

internal actual val adaptiveSheetDrawsScrim: Boolean = false

@Composable
internal actual fun AdaptiveDialogWindow() = Unit

@Composable
actual fun DialogSystemBars() = Unit

internal actual fun fullScreenDialogProperties(): DialogProperties = DialogProperties(usePlatformDefaultWidth = false)

// The dates are picked in the system calendar: the Material one is not shown on iOS.
@Composable
internal actual fun RussianLocale(content: @Composable () -> Unit) = content()

internal actual fun platformKeyPage(): KeyPage? = null
