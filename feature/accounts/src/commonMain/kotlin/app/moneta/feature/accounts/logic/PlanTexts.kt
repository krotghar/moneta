package app.moneta.feature.accounts.logic

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.plan.effectivePaymentMinor
import app.moneta.core.model.account.plan.endDate
import app.moneta.core.model.account.plan.loanPrincipalMinor
import app.moneta.core.model.account.plan.monthlyContributionMinor
import app.moneta.core.model.account.plan.progress
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs

private val monthsDative = listOf(
    "январю", "февралю", "марту", "апрелю", "маю", "июню",
    "июлю", "августу", "сентябрю", "октябрю", "ноябрю", "декабрю",
)

private val ROUGH_CURRENCIES = setOf("AMD", "RUB")

private fun unitMinor(currency: CurrencyCode): Long {
    var unit = 1L
    repeat(CurrencyMinorUnits.of(currency)) { unit *= 10 }
    return unit
}

/** The step of `≈` amounts of the schedules: 10 ֏ (and ₽), one unit of any other currency. */
internal fun approxStepMinor(currency: CurrencyCode): Long =
    unitMinor(currency) * if (currency.value in ROUGH_CURRENCIES) 10 else 1

/** The step the monthly contribution of a goal is rounded up to: 1 000 ֏ (and ₽), 10 units of any other currency. */
internal fun goalStepMinor(currency: CurrencyCode): Long =
    unitMinor(currency) * if (currency.value in ROUGH_CURRENCIES) 1_000 else 10

/** [minor] rounded to the [approxStepMinor], half away from zero. */
internal fun approx(minor: Long, currency: CurrencyCode): Money {
    val step = approxStepMinor(currency)
    val magnitude = (abs(minor) + step / 2) / step * step
    return Money(if (minor < 0) -magnitude else magnitude, currency)
}

/** Whole units with thousands separators and without the currency sign: `1 807 280`. */
internal fun plainAmount(minor: Long, currency: CurrencyCode): String =
    formatAmount(minor, currency, AmountSign.Auto, wholeUnits = true).substringBeforeLast(' ')

/** [plainAmount] of [approx]. */
internal fun approxPlain(minor: Long, currency: CurrencyCode): String = plainAmount(approx(minor, currency).amountMinor, currency)

/** The plan of a loan: the stored one, or an annuity over the start balance of an imported loan. */
internal fun loanPlanOf(account: Account): LoanPlan? =
    account.loanPlan ?: loanPrincipalMinor(account)?.let { LoanPlan(it, LoanPaymentKind.ANNUITY, null) }

private fun rateText(terms: LoanTerms): String = "${terms.interestRatePercent.toPlainString().replace('.', ',')}\u00A0%"

private fun periodWord(step: Int, unit: PeriodUnit): String = when {
    step == 1 && unit == PeriodUnit.DAY -> "ежедневно"
    step == 1 && unit == PeriodUnit.WEEK -> "еженедельно"
    step == 1 && unit == PeriodUnit.MONTH -> "ежемесячно"
    step == 3 && unit == PeriodUnit.MONTH -> "ежеквартально"
    step == 1 && unit == PeriodUnit.YEAR -> "ежегодно"
    unit == PeriodUnit.DAY -> "каждые $step ${ruPlural(step, "день", "дня", "дней")}"
    unit == PeriodUnit.WEEK -> "каждые $step ${ruPlural(step, "неделю", "недели", "недель")}"
    unit == PeriodUnit.MONTH -> "каждые $step мес."
    else -> "каждые $step ${ruPlural(step, "год", "года", "лет")}"
}

private fun monthYear(date: LocalDate): String = "${monthsGenitive[date.month.ordinal]} ${date.year}"

/** `9 % годовых · капитализация ежемесячно · до 15 июня 2027`; without capitalization `выплата ежемесячно`. */
internal fun depositTermsText(terms: LoanTerms): String {
    val parts = mutableListOf("${rateText(terms)} годовых")
    val unit = terms.payoffUnit
    parts += when {
        unit == null -> "проценты в конце срока"
        terms.capitalization -> "капитализация ${periodWord(terms.payoffStep ?: 1, unit)}"
        else -> "выплата ${periodWord(terms.payoffStep ?: 1, unit)}"
    }
    terms.endDate()?.let { parts += "до ${RuDates.dayMonth(it)} ${it.year}" }
    return parts.joinToString(" · ")
}

/** `14 % годовых · аннуитет 64 300 ֏ · 20-го числа · до октября 2029`. */
internal fun loanTermsText(terms: LoanTerms, plan: LoanPlan?, currency: CurrencyCode, today: LocalDate): String {
    val parts = mutableListOf("${rateText(terms)} годовых")
    if (plan != null) {
        val payment = effectivePaymentMinor(terms, plan, today)?.let { formatAmount(approx(it, currency), AmountSign.None, wholeUnits = true) }
        parts += when {
            plan.kind == LoanPaymentKind.DIFFERENTIATED && plan.manualPaymentMinor == null -> "дифференцированный"
            plan.kind == LoanPaymentKind.DIFFERENTIATED -> "платёж вручную ${payment.orEmpty()}".trim()
            else -> "аннуитет ${payment.orEmpty()}".trim()
        }
    }
    parts += "${terms.startDate.day}-го числа"
    terms.endDate()?.let { parts += "до ${monthYear(it)}" }
    return parts.joinToString(" · ")
}

/** `до июня 2027`: the end of a deposit in a link text. */
internal fun untilMonthText(date: LocalDate): String = "до ${monthYear(date)}"

private fun farAway(date: LocalDate, today: LocalDate): Boolean = date > today.plus(12, DateTimeUnit.MONTH)

/** `Цель: 3 000 000 ֏ к июню`, `к июню 2028` when the date is more than 12 months away, no date — no tail. */
internal fun goalTitle(goal: AccountGoal, currency: CurrencyCode, today: LocalDate): String {
    val amount = formatAmount(Money(goal.amountMinor, currency), AmountSign.None)
    val date = goal.date ?: return "Цель: $amount"
    val month = monthsDative[date.month.ordinal]
    return if (farAway(date, today)) "Цель: $amount к $month ${date.year}" else "Цель: $amount к $month"
}

/** The hint under the goal bar: what is left and, with a date, about how much to put aside a month. */
internal fun goalHint(balanceMinor: Long, goal: AccountGoal, currency: CurrencyCode, depositTerms: LoanTerms?, today: LocalDate): String {
    val terms = depositTerms?.takeIf { it.payoffUnit != null }
    val progress = progress(balanceMinor, goal)
    if (progress.reached) return "Цель достигнута."
    val left = "Осталось ${formatAmount(Money(progress.remainingMinor, currency), AmountSign.None)}."
    val date = goal.date ?: return left
    if (date < today) return "$left Срок цели прошёл."
    val contribution = monthlyContributionMinor(balanceMinor, goal, today, terms, goalStepMinor(currency)) ?: return left
    if (contribution == 0L) return "$left Проценты доведут до цели к сроку."
    val withInterest = terms != null && terms.capitalization && terms.interestRatePercent.scaled > 0
    val day = RuDates.dayMonth(date) + if (farAway(date, today)) " ${date.year}" else ""
    val amount = formatAmount(Money(contribution, currency), AmountSign.None)
    val tail = if (withInterest) " (с учётом процентов)" else ""
    return "$left Чтобы успеть к $day — около $amount в месяц$tail. Это подсказка: сама ничего не переводит."
}

/** The caption of the goal bar in «Счета»: `67 % из 3 000 000` (no currency sign), `Цель достигнута`. */
internal fun goalStripCaption(balanceMinor: Long, goal: AccountGoal, currency: CurrencyCode): String {
    val progress = progress(balanceMinor, goal)
    if (progress.reached) return "Цель достигнута"
    return "${progress.percent}\u00A0% из ${plainAmount(goal.amountMinor, currency)}"
}
