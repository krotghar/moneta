package app.moneta.feature.operations.table.line

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.DefaultAccount
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.CategorySuggestion
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.picker.logic.PayeeStats
import app.moneta.feature.operations.table.logic.TableRefs

internal data class PayeeChoice(val name: String, val new: Boolean)

/** No side effects: a field of the line may be opened any number of times. */
internal object LineOptions {
    private const val PAYEES_SHOWN = 50


    fun start(refs: TableRefs, operations: List<Operation>, filtered: AccountId?, preferred: AccountId?): LineDraft {
        val account = refs.accounts.firstOrNull { it.id == filtered && !it.archived }
            ?: DefaultAccount.of(refs.accounts, preferred, operations, refs.today)
        return LineDraft(EntryKind.Expense, refs.today, account?.id)
    }

    fun accounts(refs: TableRefs, operations: List<Operation>, except: AccountId? = null): List<Account> =
        EntryDefaults.orderedAccounts(refs.accounts, operations, emptySet()).filter { it.id != except }

    fun payees(line: LineDraft, typed: String, refs: TableRefs, operations: List<Operation>): List<PayeeChoice> {
        return payees(typed, rankedPayees(line.kind, refs, operations))
    }

    /** The names of all the payees, the frequent ones first: the same for every character typed. */
    fun rankedPayees(kind: EntryKind, refs: TableRefs, operations: List<Operation>): List<String> {
        val wanted = if (kind == EntryKind.Income) OperationKind.INCOME else OperationKind.EXPENSE
        return PayeeStats.build(refs.names.payees.values.toList(), operations, refs.categories, wanted, refs.today).map { it.name }
    }

    fun payees(typed: String, ranked: List<String>): List<PayeeChoice> {
        val name = typed.trim()
        if (name.isEmpty()) return ranked.take(PAYEES_SHOWN).map { PayeeChoice(it, new = false) }
        val (alike, others) = ranked.mapNotNull { known -> likeness(known, name)?.let { known to it } }.sortedBy { it.second }.partition { it.second < Likeness.Inside }
        val new = PayeeChoice(name, new = true).takeIf { alike.none { it.second <= Likeness.SameLetters } }
        val room = PAYEES_SHOWN - alike.size
        val best = alike.take(PAYEES_SHOWN).map { PayeeChoice(it.first, new = false) }
        val rest = others.take(maxOf(room, 0)).map { PayeeChoice(it.first, new = false) }
        return if (best.isEmpty()) listOfNotNull(new) + rest else best + rest + listOfNotNull(new)
    }

    private enum class Likeness { Same, SameLetters, Start, WordStart, Inside }

    private fun likeness(known: String, typed: String): Likeness? {
        val name = known.trim()
        if (name.equals(typed, ignoreCase = true)) return Likeness.Same
        val text = name.lettered()
        val asked = typed.lettered()
        return when {
            text == asked -> Likeness.SameLetters
            text.startsWith(asked) -> Likeness.Start
            text.indices.any { it > 0 && !text[it - 1].isLetterOrDigit() && text.startsWith(asked, it) } -> Likeness.WordStart
            asked in text -> Likeness.Inside
            else -> null
        }
    }

    private fun String.lettered(): String = lowercase().replace('ё', 'е')

    fun usualCategory(line: LineDraft, refs: TableRefs, operations: List<Operation>): Category? {
        if (line.kind == EntryKind.Transfer) return null
        val name = line.payee.trim()
        val payee = refs.names.payees.values.firstOrNull { it.name.trim().equals(name, ignoreCase = true) } ?: return null
        val kind = if (line.kind == EntryKind.Income) OperationKind.INCOME else OperationKind.EXPENSE
        return PayeeStats.usualCategory(payee.id, kind, operations, refs.categories)
    }

    fun byAmount(line: LineDraft, refs: TableRefs, operations: List<Operation>): List<Category> {
        if (usualCategory(line, refs, operations) != null) return emptyList()
        val account = refs.accounts.firstOrNull { it.id == line.accountId } ?: return emptyList()
        val digits = CurrencyMinorUnits.of(account.currency)
        val minor = (AmountExpression.parse(line.amount, digits, account.currency)?.evaluate(digits) as? AmountResult.Value)?.minor
            ?: return emptyList()
        val mode = CategoryRule.modeFor(line.kind, account, null)
        val likely = CategorySuggestion.likely(minor, account.currency, account, mode, operations, refs.categories, refs.today)
        return likely.mapNotNull { id -> refs.categories.firstOrNull { it.id == id } }
    }

    fun withPayee(line: LineDraft, payee: String, refs: TableRefs, operations: List<Operation>): LineDraft {
        val next = line.copy(payee = payee)
        return if (next.categoryChosen) next else next.copy(categoryId = usualCategory(next, refs, operations)?.id)
    }

    fun withCategory(line: LineDraft, id: CategoryId?): LineDraft = line.copy(categoryId = id, categoryChosen = true)

    /**
     * A category chosen for another kind does not go on: an expense one would turn an income into a refund. A transfer
     * has no payee: the name typed goes to the start of its comment.
     */
    fun withKind(line: LineDraft, kind: EntryKind, refs: TableRefs, operations: List<Operation>): LineDraft {
        if (kind == line.kind) return line
        val next = line.copy(kind = kind, categoryId = null, categoryChosen = false)
        if (kind == EntryKind.Transfer) {
            val comment = listOf(line.payee.trim(), line.comment.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
            return next.copy(payee = "", comment = comment).withTarget(refs, operations)
        }
        return next.copy(categoryId = usualCategory(next, refs, operations)?.id)
    }

    fun withAccount(line: LineDraft, id: AccountId, refs: TableRefs, operations: List<Operation>): LineDraft {
        val next = line.copy(accountId = id)
        return if (next.kind == EntryKind.Transfer) next.withTarget(refs, operations) else next
    }

    private fun LineDraft.withTarget(refs: TableRefs, operations: List<Operation>): LineDraft {
        if (toAccountId != null && toAccountId != accountId) return this
        val from = refs.accounts.firstOrNull { it.id == accountId } ?: return this
        return copy(toAccountId = EntryDefaults.defaultTransferTarget(from, refs.accounts, operations)?.id)
    }
}
