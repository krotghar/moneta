package app.moneta.core.database

/** Keys of `local_state` shared outside the module. */
object LocalStateKeys {
    /** Author id of this device's records; becomes the member id after joining a family. */
    const val AUTHOR_ID = "author_id"

    /** Epoch millis of the last answered app-update check. */
    const val UPDATE_LAST_CHECK_AT = "update.last_check_at"

    /** JSON of the newest found app version that is not installed yet; empty when none. */
    const val UPDATE_AVAILABLE = "update.available"

    /** `<versionCode>:<epochMillis>` of the last reminder snackbar (or "later") for that version. */
    const val UPDATE_NUDGE = "update.nudge"

    /** versionCode of a downloaded file that waits for the install permission. */
    const val UPDATE_AWAITING_PERMISSION = "update.awaiting_permission"

    /** Id of the account a new operation starts from (6.10); absent — the first budget account. */
    const val DEFAULT_ACCOUNT = "entry.default_account"

    /** Set to "1" once the notice about the recalculated envelope tree (6.9) was dismissed on this device. */
    const val BUDGET_TREE_NOTICE_SEEN = "budget.tree_notice_seen"

    /** "0" when the daily reminder about operations waiting for «Провести» is turned off (7.6); absent — on. */
    const val REMINDER_ENABLED = "reminder.enabled"

    /** Set to "1" once the notification permission was asked for the reminder. */
    const val REMINDER_PERMISSION_ASKED = "reminder.permission_asked"

    /** Stamp of what the last reminder notification showed. */
    const val REMINDER_LAST_SHOWN = "reminder.last_shown"
}
