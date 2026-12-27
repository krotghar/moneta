package app.moneta.feature.accounts.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.component.formatShortDate
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountFormError
import app.moneta.feature.accounts.logic.PayoffChoice
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.datetime.LocalDate

/** What is typed into the account form. Kept in a view model, so it outlives the composition of the form. */
internal class AccountDraft {
    private var typed by mutableStateOf<AccountForm?>(null)
    private val dates = mutableStateMapOf<String, TypedDate>()

    /** The field the last save was refused for: the wide form keeps its error under it. */
    var refused by mutableStateOf<String?>(null)

    /** What stands in the date field [field] while the form holds [value] for it. */
    fun dateText(field: String, value: LocalDate?): String =
        dates[field]?.takeIf { it.value == value }?.text ?: value?.let(::formatShortDate).orEmpty()

    /** [value] is what the form holds after the typing: the date read, or the earlier one when the text is not a date. */
    fun typeDate(field: String, text: String, value: LocalDate?, readable: Boolean) {
        dates[field] = TypedDate(text, value, readable)
    }

    /** Drops a date typed without a year when what it was read against has changed. */
    fun forgetDate(field: String) {
        if (dates[field]?.readable == true) dates.remove(field)
    }

    /**
     * What the form would lose silently if written: it must not be saved. [wide] — the save of a card of a wide window,
     * which also refuses the terms of a deposit without a rate; the phone drops them.
     */
    fun refusal(form: AccountForm, wide: Boolean = false): Refusal? {
        val shown = buildList {
            add(AccountField.START_DATE to form.startDate)
            if (form.type == AccountType.DEPOSIT) {
                add(AccountField.DEPOSIT_OPEN to form.depositOpen)
                add(AccountField.DEPOSIT_END to form.depositEnd)
            }
        }
        val unread = shown.firstOrNull { (field, value) -> dates[field]?.let { !it.readable && it.value == value } == true }
        return when {
            unread != null -> Refusal(unread.first, UNREAD_DATE)
            // Without the amount, the rate and the term there is no loan, and a payment typed by hand would be dropped.
            form.type == AccountType.LOAN && form.manualPayment.isNotBlank() &&
                form.loanAmount.isBlank() && form.rate.isBlank() && form.termMonths.isBlank() ->
                Refusal(AccountField.LOAN_AMOUNT, AccountFormError.BadLoanAmount.text)
            wide && form.type == AccountType.DEPOSIT && form.rate.isBlank() && form.hasDepositTerms() ->
                Refusal(AccountField.RATE, AccountFormError.BadRate.text)
            else -> null
        }
    }

    /** A term, or interest paid otherwise than the form starts with. */
    private fun AccountForm.hasDepositTerms(): Boolean =
        depositEnd != null || payoff != (baseline?.payoff ?: PayoffChoice.Monthly) || capitalize != (baseline?.capitalize ?: true)

    /** The form to show: what was typed over the account as it is now ([initial]). */
    fun value(initial: AccountForm): AccountForm = typed?.onto(initial) ?: initial

    fun dirty(initial: AccountForm): Boolean = typed?.differsFrom(initial) == true || refusal(value(initial)) != null

    /** A form typed back to [initial] is no draft: it follows the account again. */
    fun edit(form: AccountForm, initial: AccountForm) {
        typed = form.takeIf { it.differsFrom(initial) }
    }

    fun clear() {
        typed = null
        dates.clear()
        refused = null
    }

    /** [value] and [edit] as a variable of the form. */
    fun over(initial: AccountForm): ReadWriteProperty<Any?, AccountForm> = object : ReadWriteProperty<Any?, AccountForm> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): AccountForm = value(initial)

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: AccountForm) = edit(value, initial)
    }

    // «Скрыть счёт» changes the account under the draft; the form has no field for it and saving does not take it.
    private fun AccountForm.differsFrom(initial: AccountForm): Boolean =
        onto(initial).copy(archived = initial.archived, baseline = initial.baseline) != initial
}

private class TypedDate(val text: String, val value: LocalDate?, val readable: Boolean)

internal class Refusal(val field: String, val text: String)

internal const val UNREAD_DATE = "Не похоже на дату, например 24.12"

/**
 * The form as it is to be written over [current]: the fields changed since the form was opened
 * ([AccountForm.baseline]) stay, the others follow [current], so that what the family changed meanwhile is not undone.
 * The type and the terms of a deposit or a loan go together, as do the fields of the goal: half of one and half of the
 * other may be impossible. A form of a new account has no baseline and is returned as it is.
 */
internal fun AccountForm.onto(current: AccountForm): AccountForm {
    val base = baseline ?: return this
    fun <T> pick(field: AccountForm.() -> T): T = if (field() != base.field()) field() else current.field()
    val typedTerms = termsGroup() != base.termsGroup()
    val terms = if (typedTerms) this else current
    val goal = if (goalGroup() != base.goalGroup()) this else current
    return current.withTerms(terms).copy(
        name = pick { name },
        currency = pick { currency },
        startBalance = pick { startBalance },
        startDate = pick { startDate },
        inBudget = pick { inBudget },
        countInSavings = pick { countInSavings },
        rateBank = pick { rateBank },
        paymentChoice = pick { paymentChoice },
        goalOn = goal.goalOn,
        goalAmount = goal.goalAmount,
        goalDate = goal.goalDate,
        // What the next comparison is against: the account, but typed terms are still told from the ones they replace.
        baseline = current.copy(baseline = null).withTerms(if (typedTerms) base else current),
    )
}

private fun AccountForm.termsGroup(): List<Any?> = listOf(
    type, rate, depositOpen, depositEnd, payoff, capitalize, loanAmount, issued, termMonths, payDay, paymentKind,
    manualPayment, loanTerms, loanPlan,
)

private fun AccountForm.goalGroup(): List<Any?> = listOf(goalOn, goalAmount, goalDate)

private fun AccountForm.withTerms(source: AccountForm): AccountForm = copy(
    type = source.type,
    rate = source.rate,
    depositOpen = source.depositOpen,
    depositEnd = source.depositEnd,
    payoff = source.payoff,
    capitalize = source.capitalize,
    loanAmount = source.loanAmount,
    issued = source.issued,
    termMonths = source.termMonths,
    payDay = source.payDay,
    paymentKind = source.paymentKind,
    manualPayment = source.manualPayment,
    loanTerms = source.loanTerms,
    loanPlan = source.loanPlan,
)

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
    const val START_DATE = "startDate"
    const val DEPOSIT_OPEN = "depositOpen"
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
