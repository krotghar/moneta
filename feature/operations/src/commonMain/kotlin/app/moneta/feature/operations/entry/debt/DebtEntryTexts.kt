package app.moneta.feature.operations.entry.debt

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import kotlin.math.abs

/**
 * Texts of the debt screen from the saldo of the chosen person in the currency of the chosen account: positive —
 * they owe the user, negative — the user owes them. No name stands in a phrase: the name is in the chips.
 */
internal object DebtEntryTexts {

    fun returnSegment(iOwe: Boolean): String = if (iOwe) "Вернул" else "Вернули"

    fun fieldLabel(kind: DebtEntryKind, iOwe: Boolean): String = when (kind) {
        DebtEntryKind.GIVE -> "Даёте в долг"
        DebtEntryKind.TAKE -> "Берёте в долг"
        DebtEntryKind.RETURN -> if (iOwe) "Вы возвращаете" else "Вам возвращают"
    }

    /** What stands now: «Мне должны 50 000 ֏»; `null` while the saldo is zero. */
    fun meta(saldoMinor: Long, currency: CurrencyCode): String? = when {
        saldoMinor > 0 -> "${Words.OWED_TO_ME} ${money(saldoMinor, currency)}"
        saldoMinor < 0 -> "${Words.I_OWE} ${money(saldoMinor, currency)}"
        else -> null
    }

    /** What the saldo becomes with [amountMinor]; `null` until an amount is typed. */
    fun hint(
        kind: DebtEntryKind,
        saldoMinor: Long,
        amountMinor: Long,
        currency: CurrencyCode,
        iOwe: Boolean,
    ): String? {
        if (amountMinor <= 0) return null
        val direction = kind.direction(iOwe)
        val next = saldoMinor + if (direction == DebtDirection.GIVEN) amountMinor else -amountMinor
        val sameSide = saldoMinor != 0L && (saldoMinor > 0) == (next > 0)
        return when {
            next == 0L -> "Рассчитаетесь"
            kind == DebtEntryKind.RETURN && sameSide && abs(next) < abs(saldoMinor) -> "Останется ${money(next, currency)}"
            kind != DebtEntryKind.RETURN && saldoMinor != 0L && !sameSide -> "Взаимозачёт: ${standing(next, currency)}"
            kind != DebtEntryKind.RETURN && saldoMinor != 0L && abs(next) < abs(saldoMinor) -> "Взаимозачёт: ${standing(next, currency)}"
            else -> "Станет: ${standing(next, currency)}"
        }
    }

    /**
     * The line under the amount of a phone: what stands now and, while the debt stays on its side, what it becomes. A set-off,
     * a change of the side and a first debt are said by [phrase] alone. [next] and [phrase] are `null` until an amount
     * is typed; [setsOff] — giving or taking that lessens the debt.
     */
    fun footer(saldoMinor: Long, next: Long?, currency: CurrencyCode, phrase: String?, kind: DebtEntryKind, edit: Boolean): DebtFooter? {
        val standing = meta(saldoMinor, currency)
        if (next == null || phrase == null) return standing?.let { DebtFooter(it) }
        if (standing == null) return DebtFooter(phrase)
        if (next == 0L) return DebtFooter(standing, "Рассчитаетесь")
        if ((saldoMinor > 0) != (next > 0)) return DebtFooter(phrase)
        val lessens = !edit && abs(next) < abs(saldoMinor)
        return when {
            !lessens -> DebtFooter(standing, "станет ${money(next, currency)}")
            kind == DebtEntryKind.RETURN -> DebtFooter(standing, phrase)
            else -> DebtFooter(phrase)
        }
    }

    /** The debt [saldoMinor] a return from an account of another currency does not close; [accountName] would. */
    fun otherCurrencyNote(saldoMinor: Long, currency: CurrencyCode, accountName: String?): String {
        val note = "Долг ${money(saldoMinor, currency)} так не закроется"
        return if (accountName == null) "$note: останется отдельной строкой" else "$note — выберите счёт «$accountName»"
    }

    /** The hint of an edit: [nextSaldoMinor] is what the saldo becomes with the edited operation as typed. */
    fun editHint(nextSaldoMinor: Long, currency: CurrencyCode): String =
        if (nextSaldoMinor == 0L) "Рассчитаетесь" else "Станет: ${standing(nextSaldoMinor, currency)}"

    private fun standing(saldoMinor: Long, currency: CurrencyCode): String =
        (if (saldoMinor > 0) "мне должны " else "я должен ") + money(saldoMinor, currency)

    private fun money(minor: Long, currency: CurrencyCode): String =
        formatAmount(Money(abs(minor), currency), AmountSign.None)
}
