package app.moneta.feature.accounts.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.moneta.core.model.account.AccountId
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountFormError
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** What is typed into the account form. Kept in a view model, so it outlives the composition of the form. */
internal class AccountDraft {
    private var typed by mutableStateOf<AccountForm?>(null)

    /** The form to show: what was typed, or [initial] while nothing is. */
    fun value(initial: AccountForm): AccountForm = typed ?: initial

    fun dirty(initial: AccountForm): Boolean = typed?.differsFrom(initial) == true

    /** A form typed back to [initial] is no draft: it follows the account again. */
    fun edit(form: AccountForm, initial: AccountForm) {
        typed = form.takeIf { it.differsFrom(initial) }
    }

    fun clear() {
        typed = null
    }

    /** [value] and [edit] as a variable of the form. */
    fun over(initial: AccountForm): ReadWriteProperty<Any?, AccountForm> = object : ReadWriteProperty<Any?, AccountForm> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): AccountForm = value(initial)

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: AccountForm) = edit(value, initial)
    }

    // «Скрыть счёт» changes the account under the draft; the form has no field for it and saving does not take it.
    private fun AccountForm.differsFrom(initial: AccountForm): Boolean =
        copy(archived = initial.archived, baseline = initial.baseline) != initial
}

/** The answer to one `save` of the account form: «Сохранить» stays disabled until it comes. */
internal sealed interface SaveResult {
    data class Saved(val id: AccountId) : SaveResult

    /** [field] — the name of the field at fault, `null` when there is none. */
    data class Failed(val field: String? = null) : SaveResult
}

/** Names of the form fields that an error can point at. */
internal object AccountField {
    const val NAME = "name"
    const val CURRENCY = "currency"
    const val BALANCE = "balance"
    const val RATE = "rate"
    const val DEPOSIT_END = "depositEnd"
    const val LOAN_AMOUNT = "loanAmount"
    const val TERM = "term"
    const val PAYMENT = "payment"
}

internal val AccountFormError.field: String?
    get() = when (this) {
        AccountFormError.EmptyName -> AccountField.NAME
        AccountFormError.BadCurrency -> AccountField.CURRENCY
        AccountFormError.BadBalance -> AccountField.BALANCE
        AccountFormError.BadRate -> AccountField.RATE
        AccountFormError.BadDepositEnd -> AccountField.DEPOSIT_END
        AccountFormError.BadLoanAmount -> AccountField.LOAN_AMOUNT
        AccountFormError.BadTerm -> AccountField.TERM
        AccountFormError.BadPayment, AccountFormError.PaymentBelowInterest -> AccountField.PAYMENT
        AccountFormError.BadGoalAmount -> null
    }
