package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.format.groupThousands
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId

/**
 * The search of the feed. Text is a case-insensitive substring of the payee, the comment, the category or its parent,
 * a tag or an account. A number («5000», «5 000», «41300,5») also finds the amounts with the same whole part, in the
 * account currency or the original one of a foreign purchase.
 */
internal class FeedSearch private constructor(private val text: String, private val wholeUnits: Long?) {

    val isEmpty: Boolean get() = text.isEmpty()

    fun matches(operation: Operation, names: Names): Boolean {
        if (isEmpty) return true
        return textOf(operation, names).any { it.lowercase().contains(text) } ||
            (wholeUnits != null && amountsOf(operation, names).any { whole(it) == wholeUnits })
    }

    /** The part of [text] to mark as found, empty when there is none; an amount is marked only by its whole part. */
    fun highlightIn(text: String): String {
        if (isEmpty) return ""
        if (text.contains(this.text, ignoreCase = true)) return this.text
        val whole = wholeUnits?.let { groupThousands(it.toString()) } ?: return ""
        val digits = text.dropWhile { !it.isDigit() }
        val found = digits.startsWith(whole) && digits.drop(whole.length).firstOrNull().let { it == null || it == ',' || it == '\u00A0' }
        return if (found) whole else ""
    }

    /** Names by id, as the feed already holds them. */
    class Names(
        val accounts: Map<AccountId, Account>,
        val categories: Map<CategoryId, Category>,
        val payees: Map<PayeeId, Payee>,
        val tags: Map<TagId, Tag>,
    ) {
        companion object {
            fun of(accounts: List<Account>, categories: List<Category>, payees: List<Payee>, tags: List<Tag>) = Names(
                accounts.associateBy { it.id },
                categories.associateBy { it.id },
                payees.associateBy { it.id },
                tags.associateBy { it.id },
            )
        }
    }

    private fun textOf(operation: Operation, names: Names): List<String> = buildList {
        operation.comment?.let(::add)
        operation.tagIds.mapNotNullTo(this) { names.tags[it]?.name }
        when (val details = operation.details) {
            is OperationDetails.Expense -> {
                details.payeeId?.let { names.payees[it]?.name }?.let(::add)
                addCategory(details.categoryId, names)
                names.accounts[details.accountId]?.name?.let(::add)
            }
            is OperationDetails.Income -> {
                details.payeeId?.let { names.payees[it]?.name }?.let(::add)
                addCategory(details.categoryId, names)
                names.accounts[details.accountId]?.name?.let(::add)
            }
            is OperationDetails.Transfer -> {
                addCategory(details.categoryId, names)
                names.accounts[details.fromAccountId]?.name?.let(::add)
                names.accounts[details.toAccountId]?.name?.let(::add)
            }
            is OperationDetails.Debt -> {
                names.payees[details.counterpartyId]?.name?.let(::add)
                addCategory(details.categoryId, names)
                names.accounts[details.accountId]?.name?.let(::add)
            }
        }
    }

    private fun MutableList<String>.addCategory(id: CategoryId?, names: Names) {
        val category = id?.let(names.categories::get) ?: return
        add(category.name)
        category.parentId?.let(names.categories::get)?.let { add(it.name) }
    }

    private fun amountsOf(operation: Operation, names: Names): List<Money> {
        fun inAccount(id: AccountId, minor: Long): Money? = names.accounts[id]?.let { Money(minor, it.currency) }
        return when (val details = operation.details) {
            is OperationDetails.Expense -> listOfNotNull(inAccount(details.accountId, details.amountMinor), details.original)
            is OperationDetails.Income -> listOfNotNull(inAccount(details.accountId, details.amountMinor), details.original)
            is OperationDetails.Transfer -> listOfNotNull(
                inAccount(details.fromAccountId, details.fromAmountMinor),
                inAccount(details.toAccountId, details.toAmountMinor),
            )
            is OperationDetails.Debt -> listOfNotNull(inAccount(details.accountId, details.amountMinor))
        }
    }

    private fun whole(money: Money): Long {
        var divisor = 1L
        repeat(CurrencyMinorUnits.of(money.currency)) { divisor *= 10 }
        return kotlin.math.abs(money.amountMinor) / divisor
    }

    companion object {
        val EMPTY = FeedSearch("", null)

        private val SPACES = Regex("[\\s\\u00A0\\u2006\\u2009\\u202F\\u2060]")
        private val NUMBER = Regex("\\d+([.,]\\d*)?")

        fun of(query: String): FeedSearch {
            val text = query.trim().lowercase()
            if (text.isEmpty()) return EMPTY
            val compact = text.replace(SPACES, "")
            val whole = if (NUMBER.matches(compact)) compact.takeWhile { it.isDigit() }.toLongOrNull() else null
            return FeedSearch(text, whole)
        }
    }
}
