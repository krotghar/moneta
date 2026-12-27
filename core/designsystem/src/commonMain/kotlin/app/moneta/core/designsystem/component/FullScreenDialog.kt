package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.moneta.core.designsystem.theme.MonetaTheme

/**
 * Full-screen dialog drawn edge to edge: the `surface` background goes under the system bars, [content] is laid out
 * inside the safe area. The dialog takes system back (Esc on desktop) and keeps taps from the screen below.
 */
@Composable
fun MtFullScreenDialog(onDismissRequest: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    MtOrdinaryKeys()
    Dialog(onDismissRequest = onDismissRequest, properties = fullScreenDialogProperties()) {
        DialogSystemBars()
        MtFieldEscape { escape ->
            Box(escape.fillMaxSize().background(MonetaTheme.colors.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
                content()
            }
        }
    }
}

/**
 * For the content of a dialog or a modal sheet: the system bars of its own window stay transparent, without the
 * contrast scrim, with the icons by the app theme. Does nothing outside a dialog window and on desktop.
 */
@Composable
expect fun DialogSystemBars()

internal expect fun fullScreenDialogProperties(): DialogProperties
