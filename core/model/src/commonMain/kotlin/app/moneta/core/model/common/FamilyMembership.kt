package app.moneta.core.model.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Whether this device syncs with a family: then the server, not a backup file, is the source of truth. */
fun interface FamilyMembership {
    fun observeInFamily(): Flow<Boolean>

    companion object {
        val None = FamilyMembership { flowOf(false) }
    }
}
