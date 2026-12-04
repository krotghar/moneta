package app.moneta.feature.accounts.schedule

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun RequestLandscape() {
    val activity = LocalContext.current.findActivity()
    // Saved across the re-creation of the Activity on rotation, otherwise the new instance would take «landscape» as the old one.
    var original by rememberSaveable { mutableStateOf<Int?>(null) }
    DisposableEffect(activity) {
        if (activity != null) {
            if (original == null) original = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        }
        onDispose {
            val saved = original
            if (activity != null && saved != null && !activity.isChangingConfigurations) activity.requestedOrientation = saved
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
