package app.moneta.feature.operations.entry

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.operations.entry.logic.EntryKind
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

/** The kind a new operation starts on: [OperationEditorRoute.prefillKind] alone, without an amount or an operation. */
internal fun startKind(route: OperationEditorRoute): EntryKind? {
    if (route.operationId != null || route.recurringId != null || route.prefillAmountMinor != null) return null
    return when (route.prefillKind) {
        "EXPENSE" -> EntryKind.Expense
        "INCOME" -> EntryKind.Income
        "TRANSFER" -> EntryKind.Transfer
        else -> null
    }
}

/** The account a new operation of [startKind] starts on: [OperationEditorRoute.prefillAccountId], when it parses. */
internal fun startAccount(route: OperationEditorRoute): AccountId? {
    if (startKind(route) == null) return null
    return runCatching { AccountId(Uuid.parse(route.prefillAccountId ?: return null)) }.getOrNull()
}

/** The receiving account a new transfer starts on: [OperationEditorRoute.prefillToAccountId], when it parses. */
internal fun startToAccount(route: OperationEditorRoute): AccountId? {
    if (startKind(route) != EntryKind.Transfer) return null
    return runCatching { AccountId(Uuid.parse(route.prefillToAccountId ?: return null)) }.getOrNull()
}

/** The target of a route in the prefill mode (`prefillAmountMinor` is set); `null` when its arguments do not parse. */
internal fun prefilledTarget(route: OperationEditorRoute): EntryTarget.Prefilled? {
    val amount = route.prefillAmountMinor ?: return null
    if (amount <= 0) return null
    val accountId = runCatching { AccountId(Uuid.parse(route.prefillAccountId ?: return null)) }.getOrNull() ?: return null
    val kind = when (route.prefillKind) {
        "EXPENSE" -> EntryKind.Expense
        "INCOME" -> EntryKind.Income
        else -> return null
    }
    val date = runCatching { LocalDate.parse(route.prefillDate ?: return null) }.getOrNull() ?: return null
    val originalAmount = route.prefillOriginalAmountMinor
    val originalCurrency = route.prefillOriginalCurrency
    val original = if (originalAmount != null && originalCurrency != null && originalAmount > 0) {
        Money(originalAmount, runCatching { CurrencyCode(originalCurrency) }.getOrNull() ?: return null)
    } else {
        null
    }
    return EntryTarget.Prefilled(accountId, kind, amount, date, route.prefillComment, original)
}
