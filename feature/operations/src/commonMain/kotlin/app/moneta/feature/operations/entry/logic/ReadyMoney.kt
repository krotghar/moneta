package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.PrefillResult
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate

internal const val RATE_SEARCH_MESSAGE = "Ищем курс — подождите или введите сумму"

/** The amounts of a form in the currencies of its accounts; [to] is `null` when it is not a transfer. */
internal data class AccountMoney(
    val from: CurrencyCode,
    val to: CurrencyCode?,
    val amount: AmountExpression,
    val toAmount: AmountExpression,
) {
    fun currencyOf(slot: AmountSlot): CurrencyCode? = if (slot == AmountSlot.From) from else to

    /** A transfer in one currency has one amount. */
    fun expressionOf(slot: AmountSlot): AmountExpression = if (slot == AmountSlot.From || from == to) amount else toAmount
}

/** The empty amount of [slot] waits for [money] in the currency of its account. */
internal data class Recount(val slot: AmountSlot, val money: Money)

/** What a change of accounts leaves in a form: the amounts [before] it, until one is typed over, and the pending [recount]. */
internal data class MoneyCarry(val before: AccountMoney? = null, val recount: Recount? = null)

internal data class CarriedMoney(val amount: AmountExpression, val toAmount: AmountExpression, val carry: MoneyCarry)

/**
 * Ready amounts on accounts in [from] and [to]: the same money, not the same number. The side whose currency stays
 * keeps its amount, the other one is counted from it. `null` — nothing to carry, the numbers stay.
 */
internal fun AccountMoney.carriedTo(from: CurrencyCode, to: CurrencyCode?, carry: MoneyCarry): CarriedMoney? {
    if (this.from == from && this.to == to) return null
    val before = carry.before
    if (before != null && before.from == from && before.to == to) return CarriedMoney(before.amount, before.toAmount, MoneyCarry())

    fun money(slot: AmountSlot): Money? {
        carry.recount?.let { if (it.slot == slot) return it.money }
        val currency = currencyOf(slot) ?: return null
        val value = expressionOf(slot).evaluate(CurrencyMinorUnits.of(currency)) as? AmountResult.Value ?: return null
        return Money(value.minor, currency)
    }

    val anchor = when {
        this.to == null -> before?.moneyOfFrom() ?: money(AmountSlot.From)
        this.from == from -> money(AmountSlot.From) ?: money(AmountSlot.To)
        else -> money(AmountSlot.To) ?: money(AmountSlot.From)
    } ?: return null

    var recount: Recount? = null
    fun amountOn(slot: AmountSlot, currency: CurrencyCode?): AmountExpression = when {
        currency == null -> AmountExpression()
        currency == currencyOf(slot) -> {
            carry.recount?.let { if (it.slot == slot) recount = it }
            expressionOf(slot)
        }
        currency == anchor.currency -> AmountExpression.ofMinor(anchor.amountMinor, CurrencyMinorUnits.of(currency))
        else -> {
            if (recount == null) recount = Recount(slot, anchor)
            AmountExpression()
        }
    }
    val amount = amountOn(AmountSlot.From, from)
    val toAmount = amountOn(AmountSlot.To, to)
    return CarriedMoney(amount, toAmount, MoneyCarry(before ?: this, recount))
}

private fun AccountMoney.moneyOfFrom(): Money? =
    (amount.evaluate(CurrencyMinorUnits.of(from)) as? AmountResult.Value)?.let { Money(it.minor, from) }

/** The amounts of a purchase on an account in [accountCurrency], to come back with it. */
internal data class PurchaseMoney(
    val accountCurrency: CurrencyCode,
    val amount: AmountExpression,
    val toAmount: AmountExpression,
    val currency: CurrencyCode?,
    val accountAmountManual: Boolean,
    val conversionSource: ConversionSource?,
    val pristine: Boolean,
)

/** [amount] is what the account paid while the purchase stays the number [purchase] it was when its currency was chosen. */
internal data class AccountPaid(val accountCurrency: CurrencyCode, val amount: AmountExpression, val purchase: AmountExpression)

internal data class RecountRequest(val recount: Recount, val accountId: AccountId, val date: LocalDate, val direction: PrefillDirection)

/** The amount [request] waits for; empty without a rate. */
internal suspend fun AmountPrefill.recounted(request: RecountRequest): AmountExpression = try {
    when (val result = prefill(request.accountId, request.recount.money, request.date, request.direction)) {
        is PrefillResult.Ready -> result.prefill.amount.let { AmountExpression.ofMinor(it.amountMinor, CurrencyMinorUnits.of(it.currency)) }
        is PrefillResult.MissingRate -> AmountExpression()
    }
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    AmountExpression()
}
