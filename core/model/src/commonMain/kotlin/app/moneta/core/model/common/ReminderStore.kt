package app.moneta.core.model.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Device state of the daily reminder about operations that wait for «Провести» (7.6); kept on this device only, not
 * synced and not in a backup: each family member decides for their own phone.
 */
interface ReminderStore {
    /** The switch in «Ещё»; on until turned off. */
    fun observeEnabled(): Flow<Boolean>

    suspend fun setEnabled(enabled: Boolean)

    /** The notification permission was asked once: it is never asked again, whatever the answer. */
    suspend fun permissionAsked(): Boolean

    suspend fun markPermissionAsked()

    /** What the last notification showed (`AwaitingReminder.stamp`); `null` — none yet. */
    suspend fun lastShown(): String?

    suspend fun setLastShown(stamp: String)

    object None : ReminderStore {
        override fun observeEnabled(): Flow<Boolean> = flowOf(false)

        override suspend fun setEnabled(enabled: Boolean) = Unit

        override suspend fun permissionAsked(): Boolean = true

        override suspend fun markPermissionAsked() = Unit

        override suspend fun lastShown(): String? = null

        override suspend fun setLastShown(stamp: String) = Unit
    }
}
