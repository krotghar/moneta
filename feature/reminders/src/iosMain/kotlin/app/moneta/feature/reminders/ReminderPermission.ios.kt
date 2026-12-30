package app.moneta.feature.reminders

import androidx.compose.runtime.Composable

// The app does not notify on iOS yet.
@Composable
actual fun ReminderPermissionEffect(wanted: Boolean) = Unit

@Composable
actual fun ReminderNotificationEffect(awaiting: Int) = Unit

@Composable
actual fun rememberNotificationsBlocked(): Boolean = false
