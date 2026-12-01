package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenReminder
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedDeletedOperation
import app.moneytracker.imports.zenmoney.model.MappedDetails
import app.moneytracker.imports.zenmoney.model.MappedOperation
import app.moneytracker.imports.zenmoney.model.PayeeRef
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** The part of a transaction or a reminder that decides its kind; both DTOs share these fields. */
internal class RawShape(
    val incomeAccount: String?,
    val outcomeAccount: String?,
    val income: ZenAmount?,
    val outcome: ZenAmount?,
    val incomeInstrument: Int?,
    val outcomeInstrument: Int?,
    val tags: List<String>,
    val merchant: String?,
    val payee: String?,
    val opIncome: ZenAmount? = null,
    val opIncomeInstrument: Int? = null,
    val opOutcome: ZenAmount? = null,
    val opOutcomeInstrument: Int? = null,
)

internal fun ZenTransaction.shape() = RawShape(
    incomeAccount, outcomeAccount, income, outcome, incomeInstrument, outcomeInstrument,
    tag.orEmpty(), merchant, payee, opIncome, opIncomeInstrument, opOutcome, opOutcomeInstrument,
)

internal fun ZenReminder.shape() = RawShape(
    incomeAccount, outcomeAccount, income, outcome, incomeInstrument, outcomeInstrument,
    tag.orEmpty(), merchant, payee,
)

internal class MappingContext(
    val currencies: Map<Int, CurrencyCode>,
    val accountCurrency: Map<String, CurrencyCode>,
    val accountTitles: Map<String, String>,
    val budgetAccountIds: Set<String>,
    val debtAccountIds: Set<String>,
    val tagTitles: Map<String, String>,
    val merchantTitles: Map<String, String>,
    val notes: MappingNotes,
)

internal sealed interface Classification {
    class Mapped(
        val details: MappedDetails,
        val labelZenIds: List<String>,
        val kind: OperationKind,
        val amount: Money,
        val primaryAccountZenId: String,
        val categoryZenId: String?,
        val payee: PayeeRef?,
        val tagsMovedToLabels: Boolean = false,
    ) : Classification

    class Skipped(val reason: SkipReason) : Classification
}

private val fallbackCurrency = CurrencyCode("USD")

private fun payeeRefOf(context: MappingContext, merchant: String?, payee: String?): PayeeRef? {
    if (merchant != null && merchant in context.merchantTitles) return PayeeRef.Merchant(merchant)
    val text = payee?.trim()
    return if (text.isNullOrEmpty()) null else PayeeRef.Name(text)
}

private fun skipped(reason: SkipReason): Classification = Classification.Skipped(reason)

/**
 * The amount in the currency of the purchase. It is only a detail of the operation, so an unreadable or pointless one
 * (unknown instrument, the account currency, not positive) is dropped instead of skipping the operation.
 */
private fun originalOf(context: MappingContext, amount: ZenAmount?, instrument: Int?, accountCurrency: CurrencyCode): Money? {
    if (amount == null) return null
    val currency = instrument?.let { context.currencies[it] }?.takeIf { it != accountCurrency } ?: return null
    val converted = amount.toMinorOrNull(currency)?.takeIf { it.minor > 0 } ?: return null
    if (converted.rounded) context.notes.roundedAmounts++
    return Money(converted.minor, currency)
}

private fun instrumentIssue(context: MappingContext, instrument: Int?, accountCurrency: CurrencyCode): SkipReason? {
    val currency = instrument?.let { context.currencies[it] } ?: return SkipReason.UNKNOWN_INSTRUMENT
    return if (currency != accountCurrency) SkipReason.CURRENCY_MISMATCH else null
}

internal fun classify(shape: RawShape, context: MappingContext): Classification {
    val notes = context.notes
    val incomeIsDebt = shape.incomeAccount in context.debtAccountIds
    val outcomeIsDebt = shape.outcomeAccount in context.debtAccountIds
    if (incomeIsDebt && outcomeIsDebt) return skipped(SkipReason.UNSUPPORTED_SHAPE)
    if (incomeIsDebt || outcomeIsDebt) return classifyDebt(shape, context, given = incomeIsDebt)

    val outCurrency = context.accountCurrency[shape.outcomeAccount]
    val inCurrency = context.accountCurrency[shape.incomeAccount]
    val out = shape.outcome.toMinorOrNull(outCurrency ?: fallbackCurrency)
    val inc = shape.income.toMinorOrNull(inCurrency ?: fallbackCurrency)
    if (out == null || inc == null || out.minor < 0 || inc.minor < 0) return skipped(SkipReason.INVALID_AMOUNT)

    val kind = when {
        out.minor > 0 && inc.minor == 0L -> OperationKind.EXPENSE
        inc.minor > 0 && out.minor == 0L -> OperationKind.INCOME
        out.minor > 0 && inc.minor > 0 -> OperationKind.TRANSFER
        else -> return skipped(SkipReason.UNSUPPORTED_SHAPE)
    }
    val usesOut = kind != OperationKind.INCOME
    val usesIn = kind != OperationKind.EXPENSE
    if ((usesOut && shape.outcomeAccount == null) || (usesIn && shape.incomeAccount == null)) {
        return skipped(SkipReason.UNSUPPORTED_SHAPE)
    }
    if ((usesOut && outCurrency == null) || (usesIn && inCurrency == null)) {
        return skipped(SkipReason.ACCOUNT_NOT_IMPORTED)
    }
    if (usesOut) instrumentIssue(context, shape.outcomeInstrument, outCurrency!!)?.let { return skipped(it) }
    if (usesIn) instrumentIssue(context, shape.incomeInstrument, inCurrency!!)?.let { return skipped(it) }
    if (kind == OperationKind.TRANSFER) {
        if (shape.outcomeAccount == shape.incomeAccount) return skipped(SkipReason.UNSUPPORTED_SHAPE)
        if (outCurrency == inCurrency && out.minor != inc.minor) return skipped(SkipReason.UNSUPPORTED_SHAPE)
    }
    if (usesOut) notes.roundedAmounts += if (out.rounded) 1 else 0
    if (usesIn) notes.roundedAmounts += if (inc.rounded) 1 else 0

    val category = shape.tags.firstOrNull()?.takeIf { it in context.tagTitles }
    val labels = shape.tags.drop(1).filter { it in context.tagTitles }.distinct()
    val payee = payeeRefOf(context, shape.merchant, shape.payee)
    return when (kind) {
        OperationKind.EXPENSE -> Classification.Mapped(
            details = MappedDetails.Expense(
                shape.outcomeAccount!!, out.minor, category, payee,
                originalOf(context, shape.opOutcome, shape.opOutcomeInstrument, outCurrency!!),
            ),
            labelZenIds = labels,
            kind = kind,
            amount = Money(out.minor, outCurrency!!),
            primaryAccountZenId = shape.outcomeAccount,
            categoryZenId = category,
            payee = payee,
        )
        OperationKind.INCOME -> Classification.Mapped(
            details = MappedDetails.Income(
                shape.incomeAccount!!, inc.minor, category, payee,
                originalOf(context, shape.opIncome, shape.opIncomeInstrument, inCurrency!!),
            ),
            labelZenIds = labels,
            kind = kind,
            amount = Money(inc.minor, inCurrency!!),
            primaryAccountZenId = shape.incomeAccount,
            categoryZenId = category,
            payee = payee,
        )
        else -> {
            val fromTracking = shape.outcomeAccount !in context.budgetAccountIds
            val toBudget = shape.incomeAccount in context.budgetAccountIds
            val tagsBecomeLabels = fromTracking && toBudget
            val transferCategory = if (tagsBecomeLabels) null else category
            val transferLabels = if (tagsBecomeLabels) shape.tags.filter { it in context.tagTitles }.distinct() else labels
            Classification.Mapped(
                details = MappedDetails.Transfer(
                    fromAccountZenId = shape.outcomeAccount!!,
                    fromAmountMinor = out.minor,
                    toAccountZenId = shape.incomeAccount!!,
                    toAmountMinor = inc.minor,
                    categoryZenId = transferCategory,
                ),
                labelZenIds = transferLabels,
                kind = OperationKind.TRANSFER,
                amount = Money(out.minor, outCurrency!!),
                primaryAccountZenId = shape.outcomeAccount,
                categoryZenId = transferCategory,
                payee = null,
                tagsMovedToLabels = tagsBecomeLabels && transferLabels.isNotEmpty(),
            )
        }
    }
}

/** Income to the debt account is money given (`GIVEN`); expense from it is money received (`RECEIVED`). */
private fun classifyDebt(shape: RawShape, context: MappingContext, given: Boolean): Classification {
    val accountId = (if (given) shape.outcomeAccount else shape.incomeAccount) ?: return skipped(SkipReason.UNSUPPORTED_SHAPE)
    val currency = context.accountCurrency[accountId] ?: return skipped(SkipReason.ACCOUNT_NOT_IMPORTED)
    val instrument = if (given) shape.outcomeInstrument else shape.incomeInstrument
    instrumentIssue(context, instrument, currency)?.let { return skipped(it) }
    val converted = (if (given) shape.outcome else shape.income).toMinorOrNull(currency)
    if (converted == null || converted.minor <= 0) return skipped(SkipReason.INVALID_AMOUNT)
    val counterparty = payeeRefOf(context, shape.merchant, shape.payee) ?: return skipped(SkipReason.COUNTERPARTY_MISSING)
    if (converted.rounded) context.notes.roundedAmounts++
    return Classification.Mapped(
        details = MappedDetails.Debt(
            accountZenId = accountId,
            amountMinor = converted.minor,
            direction = if (given) DebtDirection.GIVEN else DebtDirection.RECEIVED,
            counterparty = counterparty,
        ),
        labelZenIds = emptyList(),
        kind = OperationKind.DEBT,
        amount = Money(converted.minor, currency),
        primaryAccountZenId = accountId,
        categoryZenId = null,
        payee = counterparty,
    )
}

internal fun payeeNameOf(ref: PayeeRef?, context: MappingContext): String? = when (ref) {
    is PayeeRef.Merchant -> context.merchantTitles[ref.zenId]
    is PayeeRef.Name -> ref.text
    null -> null
}

internal class OperationMappingResult(
    val operations: List<MappedOperation>,
    val deleted: List<MappedDeletedOperation>,
    val usedLabelZenIds: Set<String>,
)

internal class OperationDates(val firstDate: LocalDate?, val earliestByAccount: Map<String, LocalDate>)

/** Dates of live (not deleted) transactions: overall first date and the first date per account. */
internal fun liveOperationDates(diff: ZenmoneyDiff): OperationDates {
    var first: LocalDate? = null
    val byAccount = mutableMapOf<String, LocalDate>()
    for (tx in diff.transaction) {
        if (tx.deleted) continue
        val date = runCatching { LocalDate.parse(tx.date) }.getOrNull() ?: continue
        if (first == null || date < first) first = date
        for (account in listOfNotNull(tx.incomeAccount, tx.outcomeAccount)) {
            val known = byAccount[account]
            if (known == null || date < known) byAccount[account] = date
        }
    }
    return OperationDates(first, byAccount)
}

internal fun mapOperations(
    diff: ZenmoneyDiff,
    context: MappingContext,
    importedRecurringIds: Set<String>,
): OperationMappingResult {
    val markerToReminder = diff.reminderMarker.mapNotNull { marker -> marker.reminder?.let { marker.id to it } }.toMap()
    val operations = mutableListOf<MappedOperation>()
    val deleted = mutableListOf<MappedDeletedOperation>()
    val usedLabels = linkedSetOf<String>()
    for (tx in diff.transaction) {
        val changed = Instant.fromEpochSeconds(tx.changed)
        if (tx.deleted) {
            deleted += MappedDeletedOperation(tx.id, changed)
            continue
        }
        val date = runCatching { LocalDate.parse(tx.date) }.getOrNull()
        if (date == null) {
            context.notes.skip(EntityKind.OPERATION, SkipReason.UNSUPPORTED_SHAPE)
            continue
        }
        when (val result = classify(tx.shape(), context)) {
            is Classification.Skipped -> context.notes.skip(EntityKind.OPERATION, result.reason)
            is Classification.Mapped -> {
                usedLabels += result.labelZenIds
                if (result.tagsMovedToLabels) context.notes.transferTagsAsLabels++
                val recurring = tx.reminderMarker?.let { markerToReminder[it] }?.takeIf { it in importedRecurringIds }
                operations += MappedOperation(
                    zenId = tx.id,
                    date = date,
                    details = result.details,
                    comment = tx.comment,
                    labelZenIds = result.labelZenIds,
                    originalPayee = tx.originalPayee,
                    recurringZenId = recurring,
                    zenCreated = Instant.fromEpochSeconds(tx.created),
                    zenChanged = changed,
                )
            }
        }
    }
    return OperationMappingResult(operations, deleted, usedLabels)
}
