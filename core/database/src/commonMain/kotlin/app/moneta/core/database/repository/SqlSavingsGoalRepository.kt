package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.WriteScope
import app.moneta.core.database.internal.metaOf
import app.moneta.core.database.internal.toBool
import app.moneta.core.database.internal.toDbDate
import app.moneta.core.database.internal.toInstant
import app.moneta.core.database.internal.toLocalDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.GoalMove
import app.moneta.core.model.account.goal.GoalMoveId
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.repository.SavingsGoalRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid
import app.moneta.core.database.Goal_move as MoveRow
import app.moneta.core.database.Savings_goal as GoalRow

internal class SqlSavingsGoalRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : SavingsGoalRepository {
    private val goals get() = database.savingsGoalQueries
    private val moves get() = database.goalMoveQueries

    override fun observeGoals(): Flow<List<SavingsGoal>> =
        goals.selectAlive().asFlow().mapToList(dispatcher).map { rows -> rows.map(::goalOf) }

    override fun observeMoves(): Flow<List<GoalMove>> =
        moves.selectAlive().asFlow().mapToList(dispatcher).map { rows -> rows.map(::moveOf) }

    override suspend fun create(accountId: AccountId, input: SavingsGoalInput): SavingsGoalId {
        val id = idGenerator.newId().toString()
        writer.write {
            val account = database.requireAccount(accountId.value.toString())
            if (account.in_budget.toBool()) throw DomainException.InvalidInput("Goals belong to accounts outside the budget")
            insertGoal(id, account.id, input.name.trim(), input.targetMinor, input.targetDate?.toDbDate())
        }
        return SavingsGoalId(id.toUuid())
    }

    override suspend fun update(id: SavingsGoalId, input: SavingsGoalInput) {
        val key = id.value.toString()
        writer.write {
            requireGoal(key)
            goals.update(input.name.trim(), input.targetMinor, input.targetDate?.toDbDate(), now, key)
            logChange(EntityType.SAVINGS_GOAL, key, ChangeType.UPDATE)
        }
    }

    override suspend fun setClosed(id: SavingsGoalId, closed: Boolean) {
        val key = id.value.toString()
        writer.write {
            val row = requireGoal(key)
            if ((row.closed_at != null) == closed) return@write
            goals.setClosed(if (closed) now else null, now, key)
            logChange(EntityType.SAVINGS_GOAL, key, ChangeType.UPDATE)
        }
    }

    override suspend fun delete(id: SavingsGoalId) {
        val key = id.value.toString()
        writer.write {
            requireGoal(key)
            if (moves.countAliveByGoal(key).executeAsOne() > 0) throw DomainException.Conflict("Goal $key has money moves")
            goals.softDelete(now, now, key)
            logChange(EntityType.SAVINGS_GOAL, key, ChangeType.DELETE)
        }
    }

    override suspend fun move(date: LocalDate, amounts: Map<SavingsGoalId, Long>) {
        writer.write {
            for ((goalId, amount) in amounts) {
                if (amount == 0L) continue
                val goal = requireGoal(goalId.value.toString())
                insertMove(goal.id, date, amount, null)
            }
        }
    }

    override suspend fun goalOf(operationId: OperationId): SavingsGoalId? = withContext(dispatcher) {
        moves.selectAliveByOperation(operationId.value.toString()).executeAsList().firstOrNull()?.let { SavingsGoalId(it.goal_id.toUuid()) }
    }

    override suspend fun link(operationId: OperationId, date: LocalDate, goalId: SavingsGoalId?) {
        val opKey = operationId.value.toString()
        writer.write {
            val existing = moves.selectAliveByOperation(opKey).executeAsList()
            val target = goalId?.value?.toString()
            if (existing.size == 1 && existing.single().goal_id == target && existing.single().date == date.toDbDate()) return@write
            existing.forEach {
                moves.softDelete(now, now, it.id)
                logChange(EntityType.GOAL_MOVE, it.id, ChangeType.DELETE)
            }
            if (target != null) {
                requireGoal(target)
                insertMove(target, date, null, opKey)
            }
        }
    }

    override suspend fun adoptAccountGoal(accountId: AccountId) {
        val accountKey = accountId.value.toString()
        writer.write {
            val account = database.requireAccount(accountKey)
            val amount = account.goal_amount ?: return@write
            val key = adoptedGoalId(accountId).toString()
            val existing = goals.selectById(key).executeAsOneOrNull()
            if (existing == null) {
                insertGoal(key, accountKey, ADOPTED_NAME, amount, account.goal_date)
            } else {
                goals.update(existing.name, amount, account.goal_date, now, key)
                if (existing.deleted_at != null) goals.restore(now, key)
                logChange(EntityType.SAVINGS_GOAL, key, ChangeType.UPDATE)
            }
            database.accountQueries.updatePlanning(
                goalAmount = null,
                goalDate = null,
                loanAmount = account.loan_amount,
                loanPaymentKind = account.loan_payment_kind,
                loanPayment = account.loan_payment,
                updatedAt = now,
                id = accountKey,
            )
            logChange(EntityType.ACCOUNT, accountKey, ChangeType.UPDATE)
        }
    }

    private fun WriteScope.requireGoal(key: String): GoalRow =
        goals.selectById(key).executeAsOneOrNull()?.takeIf { it.deleted_at == null } ?: throw DomainException.NotFound("SavingsGoal", key)

    private fun WriteScope.insertGoal(key: String, accountKey: String, name: String, targetMinor: Long, targetDate: Long?) {
        val order = goals.nextSortOrder(accountKey).executeAsOne()
        goals.insert(GoalRow(key, accountKey, name, targetMinor, targetDate, order, null, now, now, null, authorId))
        logChange(EntityType.SAVINGS_GOAL, key, ChangeType.CREATE)
    }

    private fun WriteScope.insertMove(goalKey: String, date: LocalDate, amount: Long?, operationKey: String?) {
        val key = idGenerator.newId().toString()
        moves.insert(MoveRow(key, goalKey, date.toDbDate(), amount, operationKey, now, now, null, authorId))
        logChange(EntityType.GOAL_MOVE, key, ChangeType.CREATE)
    }

    companion object {
        const val ADOPTED_NAME = "Цель"

        /** The id of the goal made from an account's old goal: the same on every device of the family. */
        fun adoptedGoalId(accountId: AccountId): Uuid = accountId.value.toLongs { most, least ->
            Uuid.fromLongs(most xor ADOPTED_MOST, least xor ADOPTED_LEAST)
        }

        private const val ADOPTED_MOST = 0x67_6f_61_6c_38_37_00_00L
        private const val ADOPTED_LEAST = 0x0a_d0_97_ed_00_00_00_00L
    }
}

private fun goalOf(r: GoalRow) = SavingsGoal(
    id = SavingsGoalId(r.id.toUuid()),
    accountId = AccountId(r.account_id.toUuid()),
    name = r.name,
    targetMinor = r.target_amount,
    targetDate = r.target_date?.toLocalDate(),
    sortOrder = r.sort_order.toInt(),
    closedAt = r.closed_at?.toInstant(),
    meta = metaOf(r.created_at, r.updated_at, r.deleted_at, r.author_id),
)

private fun moveOf(r: MoveRow) = GoalMove(
    id = GoalMoveId(r.id.toUuid()),
    goalId = SavingsGoalId(r.goal_id.toUuid()),
    date = r.date.toLocalDate(),
    amountMinor = r.amount,
    operationId = r.operation_id?.let { OperationId(it.toUuid()) },
    meta = metaOf(r.created_at, r.updated_at, r.deleted_at, r.author_id),
)
