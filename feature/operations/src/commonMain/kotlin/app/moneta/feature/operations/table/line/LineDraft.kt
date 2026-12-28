package app.moneta.feature.operations.table.line

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryError
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.noAccount
import app.moneta.feature.operations.entry.logic.EntryResult
import app.moneta.feature.operations.entry.logic.SaveWay
import app.moneta.feature.operations.table.TableColumn
import app.moneta.feature.operations.table.logic.TableRefs
import kotlinx.datetime.LocalDate

internal object LineField {
    const val KIND = "check"
    const val DATE = TableColumn.DATE
    const val PAYEE = TableColumn.PAYEE

    /** Of a transfer — the receiving account. */
    const val CATEGORY = TableColumn.CATEGORY
    const val ACCOUNT = TableColumn.ACCOUNT
    const val COMMENT = TableColumn.COMMENT
    const val AMOUNT = TableColumn.AMOUNT
}

internal data class LineDraft(
    val kind: EntryKind,
    val date: LocalDate,
    val accountId: AccountId?,
    val toAccountId: AccountId? = null,
    val payee: String = "",
    val categoryId: CategoryId? = null,
    val categoryChosen: Boolean = false,
    val comment: String = "",
    val amount: String = "",
    /** By the user; otherwise the date is always today's, see [on]. */
    val dateChosen: Boolean = false,
) {
    val hasText: Boolean
        get() = payee.isNotBlank() || categoryChosen || comment.isNotBlank() || amount.isNotBlank()

    fun check(refs: TableRefs, goalAccounts: Set<AccountId>): LineCheck {
        val from = liveAccount(accountId, refs) ?: return LineCheck.Missing(LineField.ACCOUNT, missing(accountId, refs))
        val to = if (kind == EntryKind.Transfer) {
            val target = liveAccount(toAccountId, refs) ?: return LineCheck.Missing(LineField.CATEGORY, missing(toAccountId, refs))
            if (target.id == from.id) return LineCheck.Missing(LineField.CATEGORY, EntryError.SameAccount.text)
            target
        } else {
            null
        }
        if (!categoryFits(from, to, refs)) return LineCheck.Missing(LineField.CATEGORY, CATEGORY_UNFIT)
        val typed = parsedAmount(from.currency) ?: return LineCheck.Missing(LineField.AMOUNT, AMOUNT_UNREAD)
        when (typed.evaluate(CurrencyMinorUnits.of(from.currency))) {
            AmountResult.Empty -> return LineCheck.Missing(LineField.AMOUNT, null)
            AmountResult.NotPositive -> return LineCheck.Missing(LineField.AMOUNT, EntryError.NotPositive.text)
            AmountResult.TooLarge -> return LineCheck.Missing(LineField.AMOUNT, EntryError.TooLarge.text)
            is AmountResult.Value -> Unit
        }
        if (to != null && to.currency != from.currency) return LineCheck.Form
        if (from.id in goalAccounts || to != null && to.id in goalAccounts) return LineCheck.Form
        val payeeName = if (kind == EntryKind.Transfer) "" else payee.trim()
        return when (val result = entry(from.currency, payeeId(payeeName, refs), comment).toInput(refs.accounts)) {
            is EntryResult.Invalid -> LineCheck.Missing(LineField.AMOUNT, result.error.text)
            is EntryResult.Valid -> LineCheck.Ready(result.input, payeeName, plan = SaveWay.of(date, refs.today, editing = false, posting = null) == SaveWay.Plan)
        }
    }

    fun next(): LineDraft = LineDraft(kind, date, accountId, toAccountId, dateChosen = dateChosen)

    /** The line may stay open over midnight. */
    fun on(today: LocalDate): LineDraft = if (dateChosen || date == today) this else copy(date = today)

    /** The form keeps a payee by id only, so a new name goes to the start of the comment. */
    fun toEntry(refs: TableRefs): EntryDraft {
        val currency = refs.accounts.firstOrNull { it.id == accountId }?.currency ?: CurrencyCode("XXX")
        val name = if (kind == EntryKind.Transfer) "" else payee.trim()
        val id = payeeId(name, refs)
        val text = listOf(name.takeIf { id == null }.orEmpty(), comment.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
        return entry(currency, id, text)
    }

    private fun entry(currency: CurrencyCode, payeeId: PayeeId?, text: String): EntryDraft =
        EntryDraft.empty(date, accountId, categoryId.takeIf { kind != EntryKind.Transfer }).copy(
            kind = kind,
            toAccountId = toAccountId.takeIf { kind == EntryKind.Transfer },
            amount = parsedAmount(currency) ?: AmountExpression(),
            payeeId = payeeId,
            comment = text,
        )

    private fun parsedAmount(currency: CurrencyCode): AmountExpression? =
        AmountExpression.parse(amount, CurrencyMinorUnits.of(currency), currency)

    private fun payeeId(name: String, refs: TableRefs): PayeeId? =
        if (name.isEmpty()) null else refs.names.payees.values.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }?.id

    private fun liveAccount(id: AccountId?, refs: TableRefs): Account? = refs.accounts.firstOrNull { it.id == id && !it.archived }

    private fun missing(id: AccountId?, refs: TableRefs): String =
        (if (refs.accounts.any { it.id == id }) EntryError.NoAccount else noAccount(id)).text

    private fun categoryFits(from: Account, to: Account?, refs: TableRefs): Boolean {
        if (kind == EntryKind.Transfer) return true
        val id = categoryId ?: return true
        val category = refs.categories.firstOrNull { it.id == id && !it.archived && !it.isSystem } ?: return false
        return CategoryRule.allows(CategoryRule.modeFor(kind, from, to), category) ||
            kind == EntryKind.Income && CategoryRule.allows(CategoryMode.Expense, category)
    }

    private companion object {
        const val AMOUNT_UNREAD = "Не разобрать сумму"
        const val CATEGORY_UNFIT = "Эта категория операции не подходит"
    }
}

internal sealed interface LineCheck {
    class Ready(val input: OperationInput, val payee: String, val plan: Boolean) : LineCheck

    /** No [message] — just not filled yet. */
    class Missing(val field: String, val message: String?) : LineCheck

    data object Form : LineCheck
}
