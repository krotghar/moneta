package app.moneta.core.model.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Names of the family members by author id (S1: the author of an operation is visible). Empty without a family. */
fun interface AuthorDirectory {
    fun observeNames(): Flow<Map<AuthorId, String>>

    companion object {
        val None = AuthorDirectory { flowOf(emptyMap()) }
    }
}
