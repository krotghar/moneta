package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.internal.toUuid
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.IdGenerator
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.repository.PayeeRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import app.moneytracker.core.database.Payee as PayeeRow

internal class SqlPayeeRepository(
    private val database: MoneyTrackerDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : PayeeRepository {
    private val queries get() = database.payeeQueries

    override fun observePayees(): Flow<List<Payee>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows -> rows.map { it.toDomain() }.sortedByName { it.name } }

    override suspend fun create(name: String, externalRef: ExternalRef?): PayeeId {
        requireNotBlank(name)
        val id = idGenerator.newId()
        writer.write {
            queries.insert(
                PayeeRow(
                    id = id.toString(),
                    name = name,
                    external_source = externalRef?.source?.name,
                    external_id = externalRef?.id,
                    created_at = now,
                    updated_at = now,
                    deleted_at = null,
                    author_id = authorId,
                ),
            )
            logChange(EntityType.PAYEE, id.toString(), ChangeType.CREATE)
        }
        return PayeeId(id)
    }

    override suspend fun rename(id: PayeeId, name: String) {
        requireNotBlank(name)
        val key = id.value.toString()
        writer.write {
            database.requirePayee(key)
            queries.rename(name, now, key)
            logChange(EntityType.PAYEE, key, ChangeType.UPDATE)
        }
    }

    override suspend fun delete(id: PayeeId) {
        val key = id.value.toString()
        writer.write {
            database.requirePayee(key)
            if (queries.countLiveReferences(key).executeAsOne() > 0) {
                throw DomainException.Conflict("Payee $key is referenced by live operations")
            }
            queries.softDelete(now, now, key)
            logChange(EntityType.PAYEE, key, ChangeType.DELETE)
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): Payee? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun findByName(name: String): PayeeId? = withContext(dispatcher) {
        val wanted = name.trim().lowercase()
        queries.selectAll().executeAsList()
            .firstOrNull { it.name.trim().lowercase() == wanted }
            ?.let { PayeeId(it.id.toUuid()) }
    }

    private fun requireNotBlank(name: String) {
        if (name.trim().isEmpty()) throw DomainException.InvalidInput("Payee name must not be blank")
    }
}
