package app.moneta.feature.operations.entry.debt

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.entry.logic.AmountCaret
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.MoneyCarry
import app.moneta.feature.operations.table.ACCOUNT_GONE
import kotlinx.datetime.LocalDate

/** The three segments of the debt entry; the third one is «Вернули» or, when the user owes, «Вернул». */
internal enum class DebtEntryKind {
    GIVE,
    TAKE,
    RETURN,
    ;

    /** [iOwe]: the return is the user's own («Вернул»). */
    fun direction(iOwe: Boolean): DebtDirection = when (this) {
        GIVE -> DebtDirection.GIVEN
        TAKE -> DebtDirection.RECEIVED
        RETURN -> if (iOwe) DebtDirection.GIVEN else DebtDirection.RECEIVED
    }
}

internal enum class DebtError(val text: String) {
    NoPerson("Выберите человека"),
    NoAmount("Введите сумму"),
    NotPositive("Сумма должна быть больше нуля"),
    TooLarge("Слишком большая сумма"),
    NoAccount("Выберите счёт"),
    AccountGone("$ACCOUNT_GONE — выберите заново"),
}

private const val DEFAULT_MINOR_DIGITS = 2

/**
 * What the user has typed or chosen on the debt screen. The person is [personId] or, for a new one, [newPersonName]
 * (it is created on save). [comment] and [tagIds] are not edited here, only kept.
 */
internal data class DebtDraft(
    val kind: DebtEntryKind,
    val personId: PayeeId?,
    val newPersonName: String?,
    val accountId: AccountId?,
    val amount: AmountExpression,
    val date: LocalDate,
    /** The envelope a given debt is taken from; `null` — «Без категории». */
    val categoryId: CategoryId?,
    val comment: String? = null,
    val tagIds: Set<TagId> = emptySet(),
    /** `null` — the keypad types at the end of the amount. */
    val caret: AmountCaret? = null,
    /** The side of a return, settled when it is chosen: another account must not turn the money. */
    val iReturn: Boolean = false,
    /** Of a debt whose account changed for one in another currency. */
    val carry: MoneyCarry = MoneyCarry(),
) {

    /** Taking or returning has no envelope: the category goes. */
    fun withKind(next: DebtEntryKind): DebtDraft =
        if (next == kind) this else copy(kind = next, categoryId = null)

    fun validate(accounts: List<Account>): DebtError? {
        if (personId == null && newPersonName.isNullOrBlank()) return DebtError.NoPerson
        val account = accounts.firstOrNull { it.id == accountId }
        val digits = account?.let { CurrencyMinorUnits.of(it.currency) } ?: DEFAULT_MINOR_DIGITS
        when (amount.evaluate(digits)) {
            AmountResult.Empty -> return DebtError.NoAmount
            AmountResult.NotPositive -> return DebtError.NotPositive
            AmountResult.TooLarge -> return DebtError.TooLarge
            is AmountResult.Value -> Unit
        }
        if (account == null) return if (accountId == null) DebtError.NoAccount else DebtError.AccountGone
        return null
    }

    /** Only for a draft without [validate] errors. [counterparty] is [personId] or the person created from [newPersonName]. */
    fun toInput(accounts: List<Account>, counterparty: PayeeId, iOwe: Boolean): OperationInput {
        check(validate(accounts) == null) { "The draft has an error" }
        val account = accounts.first { it.id == accountId }
        val minor = (amount.evaluate(CurrencyMinorUnits.of(account.currency)) as AmountResult.Value).minor
        val direction = kind.direction(iOwe)
        val envelope = categoryId.takeIf { direction == DebtDirection.GIVEN && account.inBudget }
        val details = OperationDetails.Debt(account.id, minor, direction, counterparty, envelope)
        return OperationInput(date, details, comment?.trim()?.ifEmpty { null }, tagIds)
    }
}
