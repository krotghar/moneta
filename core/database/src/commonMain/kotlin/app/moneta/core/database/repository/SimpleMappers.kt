package app.moneta.core.database.repository

import app.moneta.core.database.internal.externalRefOf
import app.moneta.core.database.internal.metaOf
import app.moneta.core.database.internal.toBool
import app.moneta.core.database.internal.toLocalDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.database.internal.toYearMonth
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.isoDayNumber
import app.moneta.core.database.Budget_allocation as BudgetAllocationRow
import app.moneta.core.database.Exchange_rate as ExchangeRateRow
import app.moneta.core.database.Operation as OperationRow
import app.moneta.core.database.Payee as PayeeRow
import app.moneta.core.database.Recurring_operation as RecurringOperationRow
import app.moneta.core.database.Tag as TagRow

internal fun PayeeRow.toDomain(): Payee = Payee(
    id = PayeeId(id.toUuid()),
    name = name,
    externalRef = externalRefOf(external_source, external_id),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
)

internal fun TagRow.toDomain(): Tag = Tag(
    id = TagId(id.toUuid()),
    name = name,
    archived = archived.toBool(),
    externalRef = externalRefOf(external_source, external_id),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
)

internal fun OperationRow.toDomain(tagIds: Set<TagId>): Operation = Operation(
    id = OperationId(id.toUuid()),
    date = date.toLocalDate(),
    details = detailsFromColumns(
        kind, outcome_account_id, outcome_amount, income_account_id, income_amount, category_id, payee_id,
        original_amount, original_currency, conversion_source,
    ),
    comment = comment,
    tagIds = tagIds,
    recurringOperationId = recurring_operation_id?.let { RecurringOperationId(it.toUuid()) },
    originalPayee = original_payee,
    externalRef = externalRefOf(external_source, external_id),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
    reconciled = reconciled == 1L,
)

internal fun RecurringOperationRow.toDomain(): RecurringOperation = RecurringOperation(
    id = RecurringOperationId(id.toUuid()),
    details = detailsFromColumns(
        kind, outcome_account_id, outcome_amount, income_account_id, income_amount, category_id, payee_id,
    ),
    comment = comment,
    rule = RecurrenceRule(
        startDate = start_date.toLocalDate(),
        endDate = end_date?.toLocalDate(),
        unit = PeriodUnit.valueOf(interval_unit),
        step = interval_step.toInt(),
        weekdays = weekdays.toWeekdays(),
        monthDay = month_day?.toInt(),
        count = occurrence_count?.toInt(),
    ),
    externalRef = externalRefOf(external_source, external_id),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
    trackFrom = track_from?.toLocalDate(),
)

/** ISO day numbers separated by commas, `null` for «none». */
internal fun Set<DayOfWeek>.toDbWeekdays(): String? =
    takeIf { it.isNotEmpty() }?.map { it.isoDayNumber }?.sorted()?.joinToString(",")

private fun String?.toWeekdays(): Set<DayOfWeek> =
    this?.split(',')?.filter { it.isNotBlank() }?.map { DayOfWeek(it.trim().toInt()) }?.toSet().orEmpty()

internal fun BudgetAllocationRow.toDomain(): BudgetAllocation = BudgetAllocation(
    id = BudgetAllocationId(id.toUuid()),
    categoryId = app.moneta.core.model.category.CategoryId(category_id.toUuid()),
    month = month.toYearMonth(),
    amount = Money(amount, CurrencyCode(currency)),
    externalRef = externalRefOf(external_source, external_id),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
)

internal fun ExchangeRateRow.toDomain(): ExchangeRate = ExchangeRate(
    id = ExchangeRateId(id.toUuid()),
    date = date.toLocalDate(),
    base = CurrencyCode(base_currency),
    quote = CurrencyCode(quote_currency),
    rate = FixedDecimal(rate),
    source = RateSource.valueOf(source),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
)
