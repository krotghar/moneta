package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.entry.TAGS_ON_ENTRY
import app.moneta.feature.operations.table.ACCOUNT_GONE
import kotlinx.datetime.LocalDate

internal enum class AmountSlot { From, To }

internal enum class EntryError(val text: String) {
    NoAmount("Введите сумму"),
    NotPositive("Сумма должна быть больше нуля"),
    TooLarge("Слишком большая сумма"),
    NoAccount("Выберите счёт"),
    AccountGone("$ACCOUNT_GONE — выберите заново"),
    SameAccount("Выберите разные счета"),
    NoToAmount("Введите сумму зачисления"),
    NoAccountAmount("Введите сумму в валюте счёта"),
}

/** [chosen] is not among the accounts: nothing is chosen, or it was deleted while the form was open. */
internal fun noAccount(chosen: AccountId?): EntryError = if (chosen == null) EntryError.NoAccount else EntryError.AccountGone

internal sealed interface EntryResult {
    data class Valid(val input: OperationInput) : EntryResult
    data class Invalid(val error: EntryError) : EntryResult
}

/** Everything the user has typed or chosen on the entry screen; [toInput] turns it into an operation. */
internal data class EntryDraft(
    val kind: EntryKind,
    val date: LocalDate,
    val accountId: AccountId?,
    val toAccountId: AccountId?,
    val amount: AmountExpression,
    val toAmount: AmountExpression,
    val focusedField: AmountSlot,
    val categoryId: CategoryId?,
    val payeeId: PayeeId?,
    val tagIds: Set<TagId>,
    val comment: String,
    /**
     * Currency of the purchase of an expense or income when it is not the account's one; `null` — the account
     * currency, one amount. Then [amount] is the original amount and [toAmount] the amount in the account currency.
     */
    val currency: CurrencyCode? = null,
    /** The amount in the account currency was typed by the user, so a rate no longer replaces it. */
    val accountAmountManual: Boolean = false,
    /** Where the amount in the account currency came from. */
    val conversionSource: ConversionSource? = null,
    /** A loaded operation whose original amount, currency, date, kind and account are not touched yet. */
    val pristine: Boolean = false,
    /**
     * Order of the quick category tiles pinned by a manual category choice; `null` — the grid follows the typed
     * amount.
     */
    val categoryOrder: List<CategoryId>? = null,
    /** `null` — the keypad types at the end of the amount. */
    val caret: AmountCaret? = null,
    /** Of a transfer whose account changed for one in another currency. */
    val carry: MoneyCarry = MoneyCarry(),
    /** The amounts of an expense or income before its account changed for one in another currency. */
    val purchaseBefore: PurchaseMoney? = null,
    /** What the account paid before another currency was chosen for the purchase by hand. */
    val paidBefore: AccountPaid? = null,
) {

    fun amountOf(slot: AmountSlot): AmountExpression = if (slot == AmountSlot.From) amount else toAmount

    /**
     * [isEdit]: tags the operation already has are kept even when the tags row is switched off by
     * [TAGS_ON_ENTRY].
     */
    fun toInput(accounts: List<Account>, isEdit: Boolean = false): EntryResult {
        val from = accounts.firstOrNull { it.id == accountId } ?: return EntryResult.Invalid(noAccount(accountId))
        val to = if (kind == EntryKind.Transfer) {
            accounts.firstOrNull { it.id == toAccountId } ?: return EntryResult.Invalid(noAccount(toAccountId))
        } else {
            null
        }
        if (to != null && to.id == from.id) return EntryResult.Invalid(EntryError.SameAccount)

        val foreign = currency?.takeIf { kind != EntryKind.Transfer && it != from.currency }
        val typedMinor = when (val result = amount.evaluate(CurrencyMinorUnits.of(foreign ?: from.currency))) {
            AmountResult.Empty -> return EntryResult.Invalid(EntryError.NoAmount)
            AmountResult.NotPositive -> return EntryResult.Invalid(EntryError.NotPositive)
            AmountResult.TooLarge -> return EntryResult.Invalid(EntryError.TooLarge)
            is AmountResult.Value -> result.minor
        }
        var original: Money? = null
        var source: ConversionSource? = null
        val fromMinor = if (foreign == null) {
            typedMinor
        } else {
            original = Money(typedMinor, foreign)
            source = conversionSource ?: ConversionSource.MANUAL
            when (val result = toAmount.evaluate(CurrencyMinorUnits.of(from.currency))) {
                AmountResult.Empty -> return EntryResult.Invalid(EntryError.NoAccountAmount)
                AmountResult.NotPositive -> return EntryResult.Invalid(EntryError.NotPositive)
                AmountResult.TooLarge -> return EntryResult.Invalid(EntryError.TooLarge)
                is AmountResult.Value -> result.minor
            }
        }
        val details = when (kind) {
            EntryKind.Expense -> OperationDetails.Expense(from.id, fromMinor, categoryId, payeeId, original, source)
            EntryKind.Income -> OperationDetails.Income(from.id, fromMinor, categoryId, payeeId, original, source)
            EntryKind.Transfer -> {
                requireNotNull(to)
                val toMinor = if (to.currency == from.currency) {
                    fromMinor
                } else {
                    when (val result = toAmount.evaluate(CurrencyMinorUnits.of(to.currency))) {
                        AmountResult.Empty -> return EntryResult.Invalid(EntryError.NoToAmount)
                        AmountResult.NotPositive -> return EntryResult.Invalid(EntryError.NotPositive)
                        AmountResult.TooLarge -> return EntryResult.Invalid(EntryError.TooLarge)
                        is AmountResult.Value -> result.minor
                    }
                }
                val category = if (CategoryRule.modeFor(kind, from, to) == CategoryMode.TransferOptional) categoryId else null
                OperationDetails.Transfer(from.id, fromMinor, to.id, toMinor, category)
            }
        }
        val tags = if (TAGS_ON_ENTRY || isEdit) tagIds else emptySet()
        return EntryResult.Valid(OperationInput(date, details, comment.trim().ifEmpty { null }, tags))
    }

    companion object {
        private const val DEFAULT_MINOR_DIGITS = 2


        fun empty(date: LocalDate, accountId: AccountId?, categoryId: CategoryId?) = EntryDraft(
            kind = EntryKind.Expense,
            date = date,
            accountId = accountId,
            toAccountId = null,
            amount = AmountExpression(),
            toAmount = AmountExpression(),
            focusedField = AmountSlot.From,
            categoryId = categoryId,
            payeeId = null,
            tagIds = emptySet(),
            comment = "",
        )

        private fun EntryDraft.withAmounts(
            accountId: AccountId,
            amountMinor: Long,
            original: Money?,
            source: ConversionSource?,
            digits: (AccountId) -> Int,
        ): EntryDraft {
            if (original == null) return copy(amount = AmountExpression.ofMinor(amountMinor, digits(accountId)))
            return copy(
                amount = AmountExpression.ofMinor(original.amountMinor, CurrencyMinorUnits.of(original.currency)),
                toAmount = AmountExpression.ofMinor(amountMinor, digits(accountId), padFraction = true),
                currency = original.currency,
                conversionSource = source,
                accountAmountManual = source == ConversionSource.MANUAL || source == ConversionSource.IMPORT,
                pristine = true,
            )
        }

        /** Draft of an existing operation; `null` for a debt, which this screen cannot edit. */
        fun fromOperation(operation: Operation, accounts: List<Account>): EntryDraft? =
            fromDetails(operation.details, operation.date, operation.comment, operation.tagIds, accounts)

        /** Draft of [details] on [date]; `null` for a debt. Also the start of «Провести» from a rule. */
        fun fromDetails(
            details: OperationDetails,
            date: LocalDate,
            comment: String?,
            tagIds: Set<TagId>,
            accounts: List<Account>,
        ): EntryDraft? {
            fun digits(id: AccountId) = accounts.firstOrNull { it.id == id }?.let { CurrencyMinorUnits.of(it.currency) } ?: DEFAULT_MINOR_DIGITS
            val base = empty(date, null, null).copy(
                tagIds = tagIds,
                comment = comment.orEmpty(),
            )
            return when (details) {
                is OperationDetails.Expense -> base.copy(
                    kind = EntryKind.Expense,
                    accountId = details.accountId,
                    categoryId = details.categoryId,
                    payeeId = details.payeeId,
                ).withAmounts(details.accountId, details.amountMinor, details.original, details.conversionSource, ::digits)
                is OperationDetails.Income -> base.copy(
                    kind = EntryKind.Income,
                    accountId = details.accountId,
                    categoryId = details.categoryId,
                    payeeId = details.payeeId,
                ).withAmounts(details.accountId, details.amountMinor, details.original, details.conversionSource, ::digits)
                is OperationDetails.Transfer -> base.copy(
                    kind = EntryKind.Transfer,
                    accountId = details.fromAccountId,
                    toAccountId = details.toAccountId,
                    amount = AmountExpression.ofMinor(details.fromAmountMinor, digits(details.fromAccountId)),
                    toAmount = AmountExpression.ofMinor(details.toAmountMinor, digits(details.toAccountId)),
                    categoryId = details.categoryId,
                )
                is OperationDetails.Debt -> null
            }
        }
    }
}
