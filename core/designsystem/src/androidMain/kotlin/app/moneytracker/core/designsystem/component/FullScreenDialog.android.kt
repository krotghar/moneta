package app.moneytracker.core.designsystem.component

import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme

@Composable
actual fun DialogSystemBars() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val light = MoneyTrackerTheme.colors.surface.luminance() > 0.5f
    SideEffect { window.applyTransparentBars(light) }
}

@Suppress("DEPRECATION")
private fun Window.applyTransparentBars(light: Boolean) {
    statusBarColor = Color.TRANSPARENT
    navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        isStatusBarContrastEnforced = false
        isNavigationBarContrastEnforced = false
    }
    // Below 35 the legacy flags, as androidx does: a layout params update on 30–34 drops the controller appearance.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
    } else {
        val flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        decorView.systemUiVisibility = if (light) decorView.systemUiVisibility or flags else decorView.systemUiVisibility and flags.inv()
    }
}

internal actual fun fullScreenDialogProperties(): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
