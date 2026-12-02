package app.moneta.core.database.internal

import app.moneta.core.database.LocalStateKeys
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.AuthorProvider
import app.moneta.core.model.common.IdGenerator

internal class LocalAuthorProvider(
    private val database: MonetaDatabase,
    private val idGenerator: IdGenerator,
) : AuthorProvider {
    /** Read on every call: joining a family replaces the device's author id with its member id. */
    override fun currentAuthorId(): AuthorId = database.transactionWithResult {
        val queries = database.settingQueries
        val stored = queries.selectLocal(LocalStateKeys.AUTHOR_ID).executeAsOneOrNull()
        val value = stored ?: idGenerator.newId().toString().also { queries.insertLocal(LocalStateKeys.AUTHOR_ID, it) }
        AuthorId(value.toUuid())
    }
}
