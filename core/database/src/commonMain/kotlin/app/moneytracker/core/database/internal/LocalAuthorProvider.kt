package app.moneytracker.core.database.internal

import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.AuthorProvider
import app.moneytracker.core.model.common.IdGenerator

internal class LocalAuthorProvider(
    private val database: MoneyTrackerDatabase,
    private val idGenerator: IdGenerator,
) : AuthorProvider {
    private val authorId: AuthorId by lazy {
        database.transactionWithResult {
            val queries = database.settingQueries
            val stored = queries.selectLocal(AUTHOR_KEY).executeAsOneOrNull()
            val value = stored ?: idGenerator.newId().toString().also { queries.insertLocal(AUTHOR_KEY, it) }
            AuthorId(value.toUuid())
        }
    }

    override fun currentAuthorId(): AuthorId = authorId

    private companion object {
        const val AUTHOR_KEY = "author_id"
    }
}
