package app.moneta.feature.reminders

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.moneta.core.model.common.ReminderStore
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

@Composable
actual fun ReminderPermissionEffect(wanted: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val store = koinInject<ReminderStore>()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(wanted) {
        if (!wanted) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted || store.permissionAsked() || !store.observeEnabled().first()) return@LaunchedEffect
        store.markPermissionAsked()
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
actual fun ReminderNotificationEffect(awaiting: Int) {
    val context = LocalContext.current
    val store = koinInject<ReminderStore>()
    val enabled by remember(store) { store.observeEnabled() }.collectAsState(true)
    LaunchedEffect(awaiting, enabled) {
        if (awaiting == 0 || !enabled) NotificationManagerCompat.from(context).cancel(AwaitingReminderWorker.NOTIFICATION_ID)
    }
}

@Composable
actual fun rememberNotificationsBlocked(): Boolean {
    val context = LocalContext.current
    var blocked by remember { mutableStateOf(notificationsBlocked(context)) }
    LifecycleResumeEffect(context) {
        blocked = notificationsBlocked(context)
        onPauseOrDispose { }
    }
    return blocked
}

private fun notificationsBlocked(context: Context): Boolean {
    val refused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    return refused || !NotificationManagerCompat.from(context).areNotificationsEnabled()
}
