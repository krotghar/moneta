package app.moneta.feature.reminders

import androidx.compose.runtime.Composable

/**
 * Asks for the notification permission once, when [wanted] first becomes true: a future operation was saved or
 * something waits for «Провести». Refused — never asked again, the counter on «Операции» stays. Nothing on desktop.
 */
@Composable
expect fun ReminderPermissionEffect(wanted: Boolean)

/** The shown reminder goes away once nothing waits or reminders are switched off, not at the next daily run. Nothing on desktop. */
@Composable
expect fun ReminderNotificationEffect(awaiting: Int)

/** The system does not let the app notify: the permission is refused or notifications are off. Re-checked on return to the app. */
@Composable
expect fun rememberNotificationsBlocked(): Boolean
