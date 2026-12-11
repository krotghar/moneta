package app.moneta.sync.client.codec

import app.moneta.core.database.Account
import app.moneta.core.database.Budget_allocation
import app.moneta.core.database.Category
import app.moneta.core.database.Category_goal
import app.moneta.core.database.Exchange_rate
import app.moneta.core.database.Goal_move
import app.moneta.core.database.Hidden_recurring_pattern
import app.moneta.core.database.Operation
import app.moneta.core.database.Payee
import app.moneta.core.database.Recurring_occurrence
import app.moneta.core.database.Recurring_operation
import app.moneta.core.database.Savings_goal
import app.moneta.core.database.Setting
import app.moneta.core.database.SyncQueries
import app.moneta.core.database.Tag
import app.moneta.sync.protocol.entity.SyncKeys
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.serialization.json.JsonPrimitive

internal object Codecs {
    /** Dependency order of `protocol.md` §6.3: referenced records are written first. */
    val all: List<EntityCodec> = listOf(
        AccountCodec, CategoryCodec, PayeeCodec, TagCodec, RecurringOperationCodec, OperationCodec,
        RecurringOccurrenceCodec, BudgetAllocationCodec, CategoryGoalCodec, ExchangeRateCodec, SettingCodec,
        HiddenPatternCodec, SavingsGoalCodec, GoalMoveCodec,
    )
    private val byType = all.associateBy { it.type }

    fun of(type: EntityType): EntityCodec = byType.getValue(type)
    fun ofName(name: String): EntityCodec? = EntityType.entries.firstOrNull { it.name == name }?.let(::of)
}

internal object AccountCodec : EntityCodec(EntityType.ACCOUNT) {
    override val defaults = mapOf("archived" to JsonPrimitive(false), "countInSavings" to JsonPrimitive(true))

    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.accountById(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allAccounts().executeAsList().map(::encode)

    private fun encode(r: Account) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "name" to V.str(r.name), "type" to V.str(r.type), "currency" to V.str(r.currency),
        "inBudget" to V.bool(r.in_budget), "archived" to V.bool(r.archived), "startBalance" to V.long(r.start_balance),
        "startDate" to V.date(r.start_date), "termsInterestRate" to V.long(r.terms_interest_rate),
        "termsStartDate" to V.date(r.terms_start_date), "termsPeriodCount" to V.long(r.terms_period_count),
        "termsPeriodUnit" to V.str(r.terms_period_unit), "termsCapitalization" to V.bool(r.terms_capitalization),
        "termsPayoffStep" to V.long(r.terms_payoff_step), "termsPayoffUnit" to V.str(r.terms_payoff_unit),
        "externalSource" to V.str(r.external_source), "externalId" to V.str(r.external_id),
        "rateBank" to V.str(r.rate_bank), "paymentSystem" to V.str(r.payment_system),
        "countInSavings" to V.bool(r.count_in_savings), "goalAmount" to V.long(r.goal_amount),
        "goalDate" to V.date(r.goal_date), "loanAmount" to V.long(r.loan_amount),
        "loanPaymentKind" to V.str(r.loan_payment_kind), "loanPayment" to V.long(r.loan_payment),
        deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Account(
            id = id, name = fields.reqStr("name"), type = fields.reqStr("type"), currency = fields.reqStr("currency"),
            in_budget = fields.bool("inBudget") ?: 1, archived = fields.bool("archived") ?: 0,
            start_balance = fields.reqLong("startBalance"), start_date = fields.reqDate("startDate"),
            terms_interest_rate = fields.long("termsInterestRate"), terms_start_date = fields.date("termsStartDate"),
            terms_period_count = fields.long("termsPeriodCount"), terms_period_unit = fields.str("termsPeriodUnit"),
            terms_capitalization = fields.bool("termsCapitalization"), terms_payoff_step = fields.long("termsPayoffStep"),
            terms_payoff_unit = fields.str("termsPayoffUnit"), external_source = fields.str("externalSource"),
            external_id = fields.str("externalId"), created_at = meta.createdAt, updated_at = meta.updatedAt,
            deleted_at = fields.long("deletedAt"), author_id = meta.authorId, rate_bank = fields.str("rateBank"),
            payment_system = fields.str("paymentSystem"), count_in_savings = fields.bool("countInSavings") ?: 1,
            goal_amount = fields.long("goalAmount"), goal_date = fields.date("goalDate"),
            loan_amount = fields.long("loanAmount"), loan_payment_kind = fields.str("loanPaymentKind"),
            loan_payment = fields.long("loanPayment"),
        )
        if (q.accountById(id).executeAsOneOrNull() == null) {
            q.insertAccountRow(row)
        } else {
            q.updateAccountRow(
                row.name, row.type, row.currency, row.in_budget, row.archived, row.start_balance, row.start_date,
                row.terms_interest_rate, row.terms_start_date, row.terms_period_count, row.terms_period_unit,
                row.terms_capitalization, row.terms_payoff_step, row.terms_payoff_unit, row.external_source,
                row.external_id, row.created_at, row.updated_at, row.deleted_at, row.author_id, row.rate_bank,
                row.payment_system, row.count_in_savings, row.goal_amount, row.goal_date, row.loan_amount,
                row.loan_payment_kind, row.loan_payment, row.id,
            )
        }
    }
}

internal object CategoryCodec : EntityCodec(EntityType.CATEGORY) {
    override val defaults = mapOf("archived" to JsonPrimitive(false), "isSystem" to JsonPrimitive(false))

    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.categoryById(id).executeAsOneOrNull()?.let(::encode)

    /** Parents first: a child's `parent_id` must point to an existing row. */
    override fun readAll(q: SyncQueries) = q.allCategories().executeAsList().sortedBy { it.parent_id != null }.map(::encode)

    private fun encode(r: Category) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "parentId" to V.str(r.parent_id), "name" to V.str(r.name), "kind" to V.str(r.kind),
        "archived" to V.bool(r.archived), "isSystem" to V.bool(r.is_system), "color" to V.long(r.color),
        "icon" to V.str(r.icon), "externalSource" to V.str(r.external_source), "externalId" to V.str(r.external_id),
        deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Category(
            id = id, parent_id = fields.str("parentId"), name = fields.reqStr("name"), kind = fields.reqStr("kind"),
            archived = fields.bool("archived") ?: 0, is_system = fields.bool("isSystem") ?: 0,
            color = fields.long("color"), icon = fields.str("icon"), external_source = fields.str("externalSource"),
            external_id = fields.str("externalId"), created_at = meta.createdAt, updated_at = meta.updatedAt,
            deleted_at = fields.long("deletedAt"), author_id = meta.authorId,
        )
        if (q.categoryById(id).executeAsOneOrNull() == null) {
            q.insertCategoryRow(row)
        } else {
            q.updateCategoryRow(
                row.parent_id, row.name, row.kind, row.archived, row.is_system, row.color, row.icon,
                row.external_source, row.external_id, row.created_at, row.updated_at, row.deleted_at, row.author_id, row.id,
            )
        }
    }
}

internal object PayeeCodec : EntityCodec(EntityType.PAYEE) {
    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.payeeById(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allPayees().executeAsList().map(::encode)

    private fun encode(r: Payee) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "name" to V.str(r.name), "externalSource" to V.str(r.external_source), "externalId" to V.str(r.external_id),
        deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Payee(
            id, fields.reqStr("name"), fields.str("externalSource"), fields.str("externalId"),
            meta.createdAt, meta.updatedAt, fields.long("deletedAt"), meta.authorId,
        )
        if (q.payeeById(id).executeAsOneOrNull() == null) {
            q.insertPayeeRow(row)
        } else {
            q.updatePayeeRow(row.name, row.external_source, row.external_id, row.created_at, row.updated_at, row.deleted_at, row.author_id, row.id)
        }
    }
}

internal object TagCodec : EntityCodec(EntityType.TAG) {
    override val defaults = mapOf("archived" to JsonPrimitive(false))

    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.tagById(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allTags().executeAsList().map(::encode)

    private fun encode(r: Tag) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "name" to V.str(r.name), "archived" to V.bool(r.archived), "externalSource" to V.str(r.external_source),
        "externalId" to V.str(r.external_id), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Tag(
            id, fields.reqStr("name"), fields.bool("archived") ?: 0, fields.str("externalSource"), fields.str("externalId"),
            meta.createdAt, meta.updatedAt, fields.long("deletedAt"), meta.authorId,
        )
        if (q.tagById(id).executeAsOneOrNull() == null) {
            q.insertTagRow(row)
        } else {
            q.updateTagRow(row.name, row.archived, row.external_source, row.external_id, row.created_at, row.updated_at, row.deleted_at, row.author_id, row.id)
        }
    }
}

internal object OperationCodec : EntityCodec(EntityType.OPERATION) {
    override val defaults = mapOf("reconciled" to JsonPrimitive(false))

    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) =
        q.operationById(id).executeAsOneOrNull()?.let { encode(it, q.operationTags(it.id).executeAsList()) }

    override fun readAll(q: SyncQueries): List<LocalRecord> {
        val tags = q.allOperationTags().executeAsList().groupBy({ it.operation_id }, { it.tag_id })
        return q.allOperations().executeAsList().map { encode(it, tags[it.id].orEmpty()) }
    }

    private fun encode(r: Operation, tags: List<String>) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "kind" to V.str(r.kind), "date" to V.date(r.date), "outcomeAccountId" to V.str(r.outcome_account_id),
        "outcomeAmount" to V.long(r.outcome_amount), "incomeAccountId" to V.str(r.income_account_id),
        "incomeAmount" to V.long(r.income_amount), "categoryId" to V.str(r.category_id), "payeeId" to V.str(r.payee_id),
        "comment" to V.str(r.comment), "recurringOperationId" to V.str(r.recurring_operation_id),
        "originalPayee" to V.str(r.original_payee), "originalAmount" to V.long(r.original_amount),
        "originalCurrency" to V.str(r.original_currency), "conversionSource" to V.str(r.conversion_source),
        "tagIds" to V.ids(tags), "externalSource" to V.str(r.external_source), "externalId" to V.str(r.external_id),
        "reconciled" to V.bool(r.reconciled), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Operation(
            id = id, kind = fields.reqStr("kind"), date = fields.reqDate("date"),
            outcome_account_id = fields.str("outcomeAccountId"), outcome_amount = fields.long("outcomeAmount"),
            income_account_id = fields.str("incomeAccountId"), income_amount = fields.long("incomeAmount"),
            category_id = fields.str("categoryId"), payee_id = fields.str("payeeId"), comment = fields.str("comment"),
            recurring_operation_id = fields.str("recurringOperationId"), original_payee = fields.str("originalPayee"),
            external_source = fields.str("externalSource"), external_id = fields.str("externalId"),
            created_at = meta.createdAt, updated_at = meta.updatedAt, deleted_at = fields.long("deletedAt"),
            author_id = meta.authorId, original_amount = fields.long("originalAmount"),
            original_currency = fields.str("originalCurrency"), conversion_source = fields.str("conversionSource"),
            reconciled = fields.bool("reconciled") ?: 0,
        )
        if (q.operationById(id).executeAsOneOrNull() == null) {
            q.insertOperationRow(row)
        } else {
            q.updateOperationRow(
                row.kind, row.date, row.outcome_account_id, row.outcome_amount, row.income_account_id, row.income_amount,
                row.category_id, row.payee_id, row.comment, row.recurring_operation_id, row.original_payee,
                row.external_source, row.external_id, row.created_at, row.updated_at, row.deleted_at, row.author_id,
                row.original_amount, row.original_currency, row.conversion_source, row.reconciled, row.id,
            )
        }
        q.deleteOperationTags(id)
        fields.ids("tagIds").forEach { q.insertOperationTag(id, it) }
    }
}

internal object RecurringOperationCodec : EntityCodec(EntityType.RECURRING_OPERATION) {
    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.recurringOperationById(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allRecurringOperations().executeAsList().map(::encode)

    private fun encode(r: Recurring_operation) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "kind" to V.str(r.kind), "outcomeAccountId" to V.str(r.outcome_account_id),
        "outcomeAmount" to V.long(r.outcome_amount), "incomeAccountId" to V.str(r.income_account_id),
        "incomeAmount" to V.long(r.income_amount), "categoryId" to V.str(r.category_id), "payeeId" to V.str(r.payee_id),
        "comment" to V.str(r.comment), "startDate" to V.date(r.start_date), "endDate" to V.date(r.end_date),
        "intervalUnit" to V.str(r.interval_unit), "intervalStep" to V.long(r.interval_step),
        "weekdays" to V.weekdays(r.weekdays), "monthDay" to V.long(r.month_day),
        "occurrenceCount" to V.long(r.occurrence_count), "trackFrom" to V.date(r.track_from),
        "externalSource" to V.str(r.external_source), "externalId" to V.str(r.external_id), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Recurring_operation(
            id = id, kind = fields.reqStr("kind"), outcome_account_id = fields.str("outcomeAccountId"),
            outcome_amount = fields.long("outcomeAmount"), income_account_id = fields.str("incomeAccountId"),
            income_amount = fields.long("incomeAmount"), category_id = fields.str("categoryId"),
            payee_id = fields.str("payeeId"), comment = fields.str("comment"), start_date = fields.reqDate("startDate"),
            end_date = fields.date("endDate"), interval_unit = fields.reqStr("intervalUnit"),
            interval_step = fields.reqLong("intervalStep"), external_source = fields.str("externalSource"),
            external_id = fields.str("externalId"), created_at = meta.createdAt, updated_at = meta.updatedAt,
            deleted_at = fields.long("deletedAt"), author_id = meta.authorId, weekdays = fields.weekdays("weekdays"),
            month_day = fields.long("monthDay"), occurrence_count = fields.long("occurrenceCount"),
            track_from = fields.date("trackFrom"),
        )
        if (q.recurringOperationById(id).executeAsOneOrNull() == null) {
            q.insertRecurringOperationRow(row)
        } else {
            q.updateRecurringOperationRow(
                row.kind, row.outcome_account_id, row.outcome_amount, row.income_account_id, row.income_amount,
                row.category_id, row.payee_id, row.comment, row.start_date, row.end_date, row.interval_unit,
                row.interval_step, row.external_source, row.external_id, row.created_at, row.updated_at, row.deleted_at,
                row.author_id, row.weekdays, row.month_day, row.occurrence_count, row.track_from, row.id,
            )
        }
    }
}

internal object RecurringOccurrenceCodec : EntityCodec(EntityType.RECURRING_OCCURRENCE) {
    override fun protocolId(q: SyncQueries, localId: String) = q.recurringOccurrenceById(localId).executeAsOneOrNull()?.let(::key)
    override fun read(q: SyncQueries, id: String) = find(q, id)?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allRecurringOccurrences().executeAsList().map(::encode)

    private fun key(r: Recurring_occurrence) = SyncKeys.recurringOccurrence(r.recurring_operation_id, V.dateText(r.date))

    private fun find(q: SyncQueries, id: String): Recurring_occurrence? {
        val (ruleId, date) = id.split('|')
        return q.recurringOccurrenceByKey(ruleId, V.dbDate(date)).executeAsOneOrNull()
    }

    private fun encode(r: Recurring_occurrence) = record(
        key(r), r.created_at, r.updated_at, r.author_id,
        "recurringOperationId" to V.str(r.recurring_operation_id), "date" to V.date(r.date), "state" to V.str(r.state),
        "operationId" to V.str(r.operation_id), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val existing = find(q, id)
        val (ruleId, date) = id.split('|')
        val row = Recurring_occurrence(
            existing?.id ?: newId(), ruleId, V.dbDate(date), fields.reqStr("state"), fields.str("operationId"),
            meta.createdAt, meta.updatedAt, fields.long("deletedAt"), meta.authorId,
        )
        if (existing == null) {
            q.insertRecurringOccurrenceRow(row)
        } else {
            q.updateRecurringOccurrenceRow(
                row.recurring_operation_id, row.date, row.state, row.operation_id, row.created_at, row.updated_at,
                row.deleted_at, row.author_id, row.id,
            )
        }
    }
}

internal object BudgetAllocationCodec : EntityCodec(EntityType.BUDGET_ALLOCATION) {
    override fun protocolId(q: SyncQueries, localId: String) = q.budgetAllocationById(localId).executeAsOneOrNull()?.let(::key)
    override fun read(q: SyncQueries, id: String) = find(q, id)?.let(::encode)

    /** One record per key: the alive row, otherwise the latest deleted one. */
    override fun readAll(q: SyncQueries) = q.allBudgetAllocations().executeAsList()
        .groupBy(::key).values.map { rows -> encode(rows.sortedWith(aliveFirst({ it.deleted_at }, { it.updated_at })).first()) }

    private fun key(r: Budget_allocation) = SyncKeys.budgetAllocation(r.category_id, V.monthText(r.month))

    private fun find(q: SyncQueries, id: String): Budget_allocation? {
        val (categoryId, month) = id.split('|')
        return q.budgetAllocationByKey(categoryId, V.dbMonth(month)).executeAsOneOrNull()
    }

    private fun encode(r: Budget_allocation) = record(
        key(r), r.created_at, r.updated_at, r.author_id,
        "categoryId" to V.str(r.category_id), "month" to V.month(r.month), "amount" to V.long(r.amount),
        "currency" to V.str(r.currency), "externalSource" to V.str(r.external_source),
        "externalId" to V.str(r.external_id), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val existing = find(q, id)
        val (categoryId, month) = id.split('|')
        val row = Budget_allocation(
            existing?.id ?: newId(), categoryId, V.dbMonth(month), fields.reqLong("amount"), fields.reqStr("currency"),
            fields.str("externalSource"), fields.str("externalId"), meta.createdAt, meta.updatedAt,
            fields.long("deletedAt"), meta.authorId,
        )
        if (existing == null) {
            q.insertBudgetAllocationRow(row)
        } else {
            q.updateBudgetAllocationRow(
                row.category_id, row.month, row.amount, row.currency, row.external_source, row.external_id,
                row.created_at, row.updated_at, row.deleted_at, row.author_id, row.id,
            )
        }
    }
}

internal object CategoryGoalCodec : EntityCodec(EntityType.CATEGORY_GOAL) {
    override fun protocolId(q: SyncQueries, localId: String) = q.categoryGoalById(localId).executeAsOneOrNull()?.category_id
    override fun read(q: SyncQueries, id: String) = q.categoryGoalByKey(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allCategoryGoals().executeAsList()
        .groupBy { it.category_id }.values.map { rows -> encode(rows.sortedWith(aliveFirst({ it.deleted_at }, { it.updated_at })).first()) }

    private fun encode(r: Category_goal) = record(
        r.category_id, r.created_at, r.updated_at, r.author_id,
        "categoryId" to V.str(r.category_id), "type" to V.str(r.type), "amount" to V.long(r.amount),
        "currency" to V.str(r.currency), "targetMonth" to V.month(r.target_month), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val existing = q.categoryGoalByKey(id).executeAsOneOrNull()
        val row = Category_goal(
            existing?.id ?: newId(), id, fields.reqStr("type"), fields.reqLong("amount"), fields.reqStr("currency"),
            fields.month("targetMonth"), meta.createdAt, meta.updatedAt, fields.long("deletedAt"), meta.authorId,
        )
        if (existing == null) {
            q.insertCategoryGoalRow(row)
        } else {
            q.updateCategoryGoalRow(
                row.category_id, row.type, row.amount, row.currency, row.target_month, row.created_at, row.updated_at,
                row.deleted_at, row.author_id, row.id,
            )
        }
    }
}

/**
 * Only manual rates are synced. The alive row of a key is unique across sources, so an incoming alive manual rate
 * takes over an official row of the same key (manual is never overwritten, T8), and an incoming deletion never touches
 * an official row.
 */
internal object ExchangeRateCodec : EntityCodec(EntityType.EXCHANGE_RATE) {
    private const val MANUAL = "MANUAL"

    override fun protocolId(q: SyncQueries, localId: String) =
        q.exchangeRateById(localId).executeAsOneOrNull()?.takeIf { it.source == MANUAL }?.let(::key)

    override fun read(q: SyncQueries, id: String) = rows(q, id).firstOrNull { it.source == MANUAL }?.let(::encode)

    override fun readAll(q: SyncQueries) = q.allManualExchangeRates().executeAsList()
        .groupBy(::key).values.map { rows -> encode(rows.sortedWith(aliveFirst({ it.deleted_at }, { it.updated_at })).first()) }

    private fun key(r: Exchange_rate) = SyncKeys.exchangeRate(V.dateText(r.date), r.base_currency, r.quote_currency)

    private fun rows(q: SyncQueries, id: String): List<Exchange_rate> {
        val (date, base, quote) = id.split('|')
        return q.exchangeRateByKey(V.dbDate(date), base, quote).executeAsList()
    }

    private fun encode(r: Exchange_rate) = record(
        key(r), r.created_at, r.updated_at, r.author_id,
        "date" to V.date(r.date), "baseCurrency" to V.str(r.base_currency), "quoteCurrency" to V.str(r.quote_currency),
        "rate" to V.long(r.rate), "source" to V.str(r.source), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val rows = rows(q, id)
        val deletedAt = fields.long("deletedAt")
        val target = rows.firstOrNull { it.deleted_at == null && (it.source == MANUAL || deletedAt == null) }
            ?: rows.firstOrNull { it.source == MANUAL }
        val (date, base, quote) = id.split('|')
        val row = Exchange_rate(
            target?.id ?: newId(), V.dbDate(date), base, quote, fields.reqLong("rate"), MANUAL,
            meta.createdAt, meta.updatedAt, deletedAt, meta.authorId,
        )
        if (target == null) {
            q.insertExchangeRateRow(row)
        } else {
            q.updateExchangeRateRow(
                row.date, row.base_currency, row.quote_currency, row.rate, row.source, row.created_at, row.updated_at,
                row.deleted_at, row.author_id, row.id,
            )
        }
    }
}

internal object SettingCodec : EntityCodec(EntityType.SETTING) {
    /** `last_import_at` is the import cursor of one device. */
    private val synced = setOf("main_currency", "budget_start_month")

    override fun protocolId(q: SyncQueries, localId: String) = localId.takeIf { it in synced }
    override fun read(q: SyncQueries, id: String) = q.settingByKey(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allSettings().executeAsList().filter { it.key in synced }.map(::encode)

    private fun encode(r: Setting) = record(r.key, r.created_at, r.updated_at, r.author_id, "value" to V.str(r.value_), deleted(r.deleted_at))

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Setting(id, fields.reqStr("value"), meta.createdAt, meta.updatedAt, fields.long("deletedAt"), meta.authorId)
        if (q.settingByKey(id).executeAsOneOrNull() == null) {
            q.insertSettingRow(row)
        } else {
            q.updateSettingRow(row.value_, row.created_at, row.updated_at, row.deleted_at, row.author_id, row.key)
        }
    }
}

internal object HiddenPatternCodec : EntityCodec(EntityType.HIDDEN_RECURRING_PATTERN) {
    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.hiddenPatternByKey(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allHiddenPatterns().executeAsList().map(::encode)

    private fun encode(r: Hidden_recurring_pattern) = record(r.key, r.created_at, r.updated_at, r.author_id, deleted(r.deleted_at))

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Hidden_recurring_pattern(id, meta.createdAt, meta.updatedAt, fields.long("deletedAt"), meta.authorId)
        if (q.hiddenPatternByKey(id).executeAsOneOrNull() == null) {
            q.insertHiddenPatternRow(row)
        } else {
            q.updateHiddenPatternRow(row.created_at, row.updated_at, row.deleted_at, row.author_id, row.key)
        }
    }
}

internal object SavingsGoalCodec : EntityCodec(EntityType.SAVINGS_GOAL) {
    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.savingsGoalById(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allSavingsGoals().executeAsList().map(::encode)

    private fun encode(r: Savings_goal) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "accountId" to V.str(r.account_id), "name" to V.str(r.name), "targetAmount" to V.long(r.target_amount),
        "targetDate" to V.date(r.target_date), "sortOrder" to V.long(r.sort_order), "closedAt" to V.long(r.closed_at),
        deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Savings_goal(
            id, fields.reqStr("accountId"), fields.reqStr("name"), fields.reqLong("targetAmount"), fields.date("targetDate"),
            fields.reqLong("sortOrder"), fields.long("closedAt"), meta.createdAt, meta.updatedAt, fields.long("deletedAt"),
            meta.authorId,
        )
        if (q.savingsGoalById(id).executeAsOneOrNull() == null) {
            q.insertSavingsGoalRow(row)
        } else {
            q.updateSavingsGoalRow(
                row.account_id, row.name, row.target_amount, row.target_date, row.sort_order, row.closed_at,
                row.created_at, row.updated_at, row.deleted_at, row.author_id, row.id,
            )
        }
    }
}

internal object GoalMoveCodec : EntityCodec(EntityType.GOAL_MOVE) {
    override fun protocolId(q: SyncQueries, localId: String) = localId
    override fun read(q: SyncQueries, id: String) = q.goalMoveById(id).executeAsOneOrNull()?.let(::encode)
    override fun readAll(q: SyncQueries) = q.allGoalMoves().executeAsList().map(::encode)

    private fun encode(r: Goal_move) = record(
        r.id, r.created_at, r.updated_at, r.author_id,
        "goalId" to V.str(r.goal_id), "date" to V.date(r.date), "amount" to V.long(r.amount),
        "operationId" to V.str(r.operation_id), deleted(r.deleted_at),
    )

    override fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String) {
        val row = Goal_move(
            id, fields.reqStr("goalId"), fields.reqDate("date"), fields.long("amount"), fields.str("operationId"),
            meta.createdAt, meta.updatedAt, fields.long("deletedAt"), meta.authorId,
        )
        if (q.goalMoveById(id).executeAsOneOrNull() == null) {
            q.insertGoalMoveRow(row)
        } else {
            q.updateGoalMoveRow(
                row.goal_id, row.date, row.amount, row.operation_id, row.created_at, row.updated_at, row.deleted_at,
                row.author_id, row.id,
            )
        }
    }
}

private fun <T> aliveFirst(deletedAt: (T) -> Long?, updatedAt: (T) -> Long): Comparator<T> =
    compareBy<T> { deletedAt(it) != null }.thenByDescending(updatedAt)
