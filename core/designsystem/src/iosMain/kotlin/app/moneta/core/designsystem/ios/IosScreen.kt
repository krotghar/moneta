package app.moneta.core.designsystem.ios

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import platform.UIKit.UIViewController

/**
 * A screen of a section for the native shell: Compose content under a native scroll view. The Swift side keeps it in a
 * `ScreenHost`, shows it with `ComposeScreen` and disposes of it when the screen has gone.
 */
abstract class IosScreen {
    val link = ScrollLink()

    /** The content; made once with [content]. */
    abstract val controller: UIViewController

    /** On the main thread until [dispose]. */
    protected val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val models = ViewModelStore()

    /** Keeps [model] until [dispose]; another one under the same [key] replaces it. */
    protected fun <T : ViewModel> keep(key: String, model: T): T = model.also { models.put(key, it) }

    /** [sheet] — the content of a sheet: the colours are a step lighter in the dark. */
    @OptIn(ExperimentalComposeUiApi::class)
    protected fun content(sheet: Boolean = false, content: @Composable () -> Unit): UIViewController =
        ComposeUIViewController(
            configure = {
                opaque = false
                // The native scroll view makes room for the keyboard.
                onFocusBehavior = OnFocusBehavior.DoNothing
            },
        ) { IosTheme(sheet, content) }

    open fun dispose() {
        scope.cancel()
        models.clear()
    }
}
