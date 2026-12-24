package app.moneta.connector.operations

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OccurrenceState
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.tag.TagId
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import kotlin.uuid.Uuid
import app.moneta.core.database.Operation as OperationRow

/** Что лежит под id операции. Запланированная операция — разовое правило, поэтому id бывает и операции, и правила. */
internal sealed interface Stored {
    data class Live(val operation: Operation) : Stored
    data class Deleted(val operation: Operation) : Stored
    data class Planned(val rule: RecurringOperation, val date: LocalDate) : Stored
    data class Skipped(val rule: RecurringOperation, val date: LocalDate) : Stored
    data class Posted(val rule: RecurringOperation, val operationId: OperationId) : Stored
    data class Repeating(val rule: RecurringOperation) : Stored
    data object RuleDeleted : Stored
}

internal val ToolContext.recurring: RecurringOperationRepository get() = get()

/**
 * Живое правило важнее удалённой операции с тем же id: перенос в будущее удаляет операцию и заводит правило с её id,
 * и возврат такой операции удвоил бы её.
 */
internal suspend fun ToolContext.stored(id: Uuid): Stored? {
    operations.observeOperation(OperationId(id)).first()?.let { return Stored.Live(it) }
    recurring.observeRecurringOperation(RecurringOperationId(id)).first()?.let {
        return occurrenceOf(it, recurring.observeHandled().first())
    }
    val key = id.toString()
    val deleted = query {
        operationQueries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
            ?.toOperation(operationQueries.selectTagsFor(key).executeAsList())
    }
    if (deleted != null) return Stored.Deleted(deleted)
    val ruleDeleted = query { recurringOperationQueries.selectByIdIncludingDeleted(key).executeAsOneOrNull() != null }
    return if (ruleDeleted) Stored.RuleDeleted else null
}

/** Состояние живого правила; [handled] — обработанные даты всех правил. */
internal suspend fun ToolContext.occurrenceOf(rule: RecurringOperation, handled: Set<OccurrenceKey>): Stored {
    if (!rule.isOneTime) return Stored.Repeating(rule)
    RecurringPlan.nextDue(rule, handled, today())?.let { return Stored.Planned(rule, it) }
    // Обработанных дат бывает несколько: правило переносили, а операцию с прежней даты вернули. Своя — та, что в правиле.
    val dates = handled.filter { it.recurringOperationId == rule.id }.map { it.date }
    val date = rule.rule.startDate.takeIf { it in dates } ?: dates.firstOrNull() ?: return Stored.RuleDeleted
    val row = query { recurringOccurrenceQueries.selectByKey(rule.id.value.toString(), date.toDbDate()).executeAsOne() }
    val postedAs = row.operation_id?.takeIf { row.state == OccurrenceState.POSTED.name }
    return if (postedAs != null) Stored.Posted(rule, OperationId(Uuid.parse(postedAs))) else Stored.Skipped(rule, date)
}

internal suspend fun ToolContext.requireStored(args: Args): Pair<Uuid, Stored> {
    val id = Uuid.parseOrNull(args.requireText("id").trim())
        ?: throw ToolError("id операции — UUID из ответа add_operation или search_operations")
    return when (val stored = stored(id)) {
        null -> throw ToolError("Операции с таким id нет. Найди её через search_operations")
        is Stored.Repeating ->
            throw ToolError("Это регулярный платёж, а не операция: используй update_recurring или disable_recurring")
        Stored.RuleDeleted ->
            throw ToolError("Запланированная операция удалена в приложении, вернуть её нельзя; создай новую через add_operation")
        else -> id to stored
    }
}

/** Есть ли запись под [id], пусть даже удалённая: операция на будущее записана правилом. */
internal suspend fun ToolContext.isStored(id: Uuid): Boolean = query {
    val key = id.toString()
    operationQueries.selectByIdIncludingDeleted(key).executeAsOneOrNull() != null ||
        recurringOperationQueries.selectByIdIncludingDeleted(key).executeAsOneOrNull() != null
}

/** Запланированная операция в виде операции: меток, цели и исходной суммы у правила нет. */
internal fun RecurringOperation.asOperation(date: LocalDate) =
    Operation(OperationId(id.value), date, details, comment, emptySet(), null, null, externalRef, meta)

/** Удалённые операции репозиторий не отдаёт. */
internal fun OperationRow.toOperation(tagIds: Collection<String>) = Operation(
    id = OperationId(Uuid.parse(id)),
    date = date.toLocalDate(),
    details = toDetails(),
    comment = comment,
    tagIds = tagIds.mapTo(mutableSetOf()) { TagId(Uuid.parse(it)) },
    recurringOperationId = recurring_operation_id?.let { RecurringOperationId(Uuid.parse(it)) },
    originalPayee = original_payee,
    externalRef = external_id?.let { ref -> external_source?.let { ExternalRef(ExternalSource.valueOf(it), ref) } },
    meta = RecordMeta(
        Instant.fromEpochMilliseconds(created_at), Instant.fromEpochMilliseconds(updated_at),
        deleted_at?.let(Instant::fromEpochMilliseconds), AuthorId(Uuid.parse(author_id)),
    ),
    reconciled = reconciled == 1L,
)

private fun OperationRow.toDetails(): OperationDetails {
    val outcome = outcome_account_id?.let { AccountId(Uuid.parse(it)) }
    val income = income_account_id?.let { AccountId(Uuid.parse(it)) }
    val category = category_id?.let { CategoryId(Uuid.parse(it)) }
    val payee = payee_id?.let { PayeeId(Uuid.parse(it)) }
    val original = original_amount?.let { Money(it, CurrencyCode(original_currency!!)) }
    val source = conversion_source?.let(ConversionSource::valueOf)
    return when (OperationKind.valueOf(kind)) {
        OperationKind.EXPENSE -> OperationDetails.Expense(outcome!!, outcome_amount!!, category, payee, original, source)
        OperationKind.INCOME -> OperationDetails.Income(income!!, income_amount!!, category, payee, original, source)
        OperationKind.TRANSFER -> OperationDetails.Transfer(outcome!!, outcome_amount!!, income!!, income_amount!!, category)
        OperationKind.DEBT -> if (outcome != null) {
            OperationDetails.Debt(outcome, outcome_amount!!, DebtDirection.GIVEN, payee!!, category)
        } else {
            OperationDetails.Debt(income!!, income_amount!!, DebtDirection.RECEIVED, payee!!)
        }
    }
}

internal fun LocalDate.toDbDate(): Long = year * 10_000L + (month.ordinal + 1) * 100L + day

internal fun Long.toLocalDate() = LocalDate((this / 10_000).toInt(), ((this / 100) % 100).toInt(), (this % 100).toInt())
