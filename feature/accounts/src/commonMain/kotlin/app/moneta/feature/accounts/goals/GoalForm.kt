package app.moneta.feature.accounts.goals

import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate

/** The text state of the goal sheet: «Название», «Сумма», «К дате». */
internal data class GoalForm(val name: String = "", val amount: String = "", val date: LocalDate? = null) {

    /** The input to save, or the first problem as a text for the screen. */
    fun validate(currency: CurrencyCode): Result = when {
        name.isBlank() -> Result.Invalid("Назовите цель")
        else -> amountMinor(currency)?.takeIf { it > 0 }
            ?.let { Result.Valid(SavingsGoalInput(name.trim(), it, date)) }
            ?: Result.Invalid("Сумма цели — больше нуля")
    }

    /** Typed text of an amount: spaces and the word joiner of the grouping are ignored, a comma is the decimal point. */
    fun amountMinor(currency: CurrencyCode): Long? = parseMinor(amount, currency)

    sealed interface Result {
        data class Valid(val input: SavingsGoalInput) : Result
        data class Invalid(val text: String) : Result
    }

    companion object {
        fun of(goal: SavingsGoal, currency: CurrencyCode) = GoalForm(
            name = goal.name,
            amount = Money(goal.targetMinor, currency).toDecimalString().replace('.', ',').removeSuffix(",00"),
            date = goal.targetDate,
        )

        fun parseMinor(text: String, currency: CurrencyCode): Long? {
            val clean = text.filterNot { it.isWhitespace() || it == '⁠' }.replace(',', '.')
            if (clean.isEmpty() || clean == "-") return null
            return try {
                Money.ofDecimal(clean, currency).amountMinor
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: ArithmeticException) {
                null
            }
        }
    }
}
