package app.moneta.sync.client

import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.AuthorId
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.uuid.Uuid

/** Author names from the cached family (`GET /v1/family`): every device is a member with the name given at joining. */
internal class FamilyAuthorDirectory(private val engine: SyncEngine) : AuthorDirectory {
    override fun observeNames(): Flow<Map<AuthorId, String>> = engine.family.map { family ->
        family?.members.orEmpty().mapNotNull { member ->
            Uuid.parseOrNull(member.id)?.let { AuthorId(it) to member.name }
        }.toMap()
    }
}
