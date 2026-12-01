package app.moneytracker.core.database.repository

import app.moneytracker.core.database.internal.externalRefOf
import app.moneytracker.core.database.internal.metaOf
import app.moneytracker.core.database.internal.toBool
import app.moneytracker.core.database.internal.toLocalDate
import app.moneytracker.core.database.internal.toUuid
import app.moneytracker.core.database.internal.toYearMonth
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.budget.BudgetAllocationId
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.core.model.recurring.RecurringOperation
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.database.Budget_allocation as BudgetAllocationRow
import app.moneytracker.core.database.Exchange_rate as ExchangeRateRow
import app.moneytracker.core.database.Operation as OperationRow
import app.moneytracker.core.database.Payee as PayeeRow
import app.moneytracker.core.database.Recurring_operation as RecurringOperationRow
import app.moneytracker.core.database.Tag as TagRow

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
    ),
    externalRef = externalRefOf(external_source, external_id),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
)

internal fun BudgetAllocationRow.toDomain(): BudgetAllocation = BudgetAllocation(
    id = BudgetAllocationId(id.toUuid()),
    categoryId = app.moneytracker.core.model.category.CategoryId(category_id.toUuid()),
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
