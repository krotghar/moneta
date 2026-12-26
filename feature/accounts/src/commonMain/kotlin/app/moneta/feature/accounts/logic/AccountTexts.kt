package app.moneta.feature.accounts.logic

import app.moneta.core.budget.takesTransferFromFreeMoney
import app.moneta.core.designsystem.mapping.categoryPath
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

internal val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

internal const val NO_CATEGORY = "Без категории"

internal fun typeLabel(type: AccountType): String = when (type) {
    AccountType.CASH -> "Наличные"
    AccountType.CARD -> "Карта"
    AccountType.BANK_ACCOUNT -> "Счёт"
    AccountType.DEPOSIT -> "Вклад"
    AccountType.LOAN -> "Кредит"
}

/** `30 ноября`, with the year when it is not the year of [today]: `30 ноября 2025`. */
internal fun longDate(date: LocalDate, today: LocalDate): String {
    val day = "${date.day} ${monthsGenitive[date.month.ordinal]}"
    return if (date.year == today.year) day else "$day ${date.year}"
}

private fun percentText(account: Account): String? =
    account.loanTerms?.interestRatePercent?.toPlainString()?.replace('.', ',')?.let { "$it %" }

/** Subtitle of an account row: `Карта · USD`, `Вклад · AMD · 9 %` (a deposit with terms), `Вклад · AMD` otherwise. */
internal fun accountSubtitle(account: Account): String {
    val tail = if (account.type == AccountType.DEPOSIT) percentText(account) else null
    return listOfNotNull(typeLabel(account.type), account.currency.value, tail).joinToString(" · ")
}

/**
 * Subtitle of the account card. A deposit and a loan with terms say the terms: `9 % годовых · капитализация
 * ежемесячно · до 15 июня 2027`; other accounts `Карта · USD`.
 */
internal fun cardSubtitle(account: Account, today: LocalDate): String {
    val terms = account.loanTerms
    if (terms != null) {
        when (account.type) {
            AccountType.DEPOSIT -> return depositTermsText(terms)
            AccountType.LOAN -> return loanTermsText(terms, loanPlanOf(account), account.currency, today)
            else -> Unit
        }
    }
    val parts = mutableListOf(typeLabel(account.type), account.currency.value)
    percentText(account)?.let { parts += "$it годовых" }
    if (terms != null && terms.periodCount != null && terms.periodUnit != null) {
        val unit = when (terms.periodUnit!!) {
            PeriodUnit.DAY -> DateTimeUnit.DAY
            PeriodUnit.WEEK -> DateTimeUnit.WEEK
            PeriodUnit.MONTH -> DateTimeUnit.MONTH
            PeriodUnit.YEAR -> DateTimeUnit.YEAR
        }
        val end = terms.startDate.plus(terms.periodCount!!, unit)
        parts += "до ${monthsGenitive[end.month.ordinal]} ${end.year}"
    }
    return parts.joinToString(" · ")
}

/**
 * What an operation means for the budget, for the caption in the account card. An expense and an income are
 * named by kind (the category is already the row title); a transfer by the budget flags of both accounts.
 */
internal fun budgetMeaning(
    details: OperationDetails,
    accountsById: Map<AccountId, Account>,
    categoriesById: Map<CategoryId, Category>,
): String = when (details) {
    is OperationDetails.Expense -> "расход"
    is OperationDetails.Income -> "доход"
    is OperationDetails.Debt -> "долг"
    is OperationDetails.Transfer -> {
        val from = accountsById[details.fromAccountId]
        val to = accountsById[details.toAccountId]
        when {
            from == null || to == null -> "перевод"
            from.inBudget && to.inBudget -> "перевод между бюджетными счетами"
            from.inBudget && details.categoryId == null && to.takesTransferFromFreeMoney -> "расход бюджета из «Свободных»"
            from.inBudget -> {
                val category = details.categoryId?.let(categoriesById::get)?.let { categoryPath(it, categoriesById) }
                "расход бюджета из конверта «${category ?: NO_CATEGORY}»"
            }
            to.inBudget -> "приход в «Свободные»"
            else -> "перевод"
        }
    }
}

/** T13: an explanation for a budget account in a foreign currency; `null` for other accounts. */
internal fun t13Note(account: Account, main: CurrencyCode): String? {
    if (!account.inBudget || account.currency == main) return null
    val symbol = currencySymbol(main)
    return "Бюджет считает операции этого счёта в $symbol по курсу на дату операции. " +
        "Остаток по текущему курсу не переоценивается, поэтому сумма в «Свободных» и конвертах " +
        "со временем может отличаться от баланса счёта в $symbol."
}

/** `30 ноября 2025`: a date with the year, for a form field. */
internal fun fullDate(date: LocalDate): String = "${date.day} ${monthsGenitive[date.month.ordinal]} ${date.year}"

/** Under the «Учитывать в бюджете» switch of the form: what the flag means in either position. */
internal fun budgetFormHint(inBudget: Boolean): String = if (inBudget) {
    "Траты — из конвертов, доходы и начальный остаток — в «Свободные»"
} else {
    "Только учёт баланса. Перевод сюда с бюджетного счёта — расход бюджета"
}

/** The sheet of the «вне бюджета» / «в бюджете» badge of the account card. */
internal fun budgetFlagInfo(inBudget: Boolean): String = if (inBudget) {
    "Доходы на этот счёт попадут в «Свободно для распределения», расходы с него — в конверты категорий."
} else {
    "Перевод с бюджетного счёта сюда считается расходом бюджета. Доходы на этот счёт в «Свободные» не попадают."
}

/** `≈ 480 560 ֏ по курсу на сегодня`: the balance of a foreign currency account in the main currency. */
internal fun approxToday(converted: Money): String = "≈ ${formatAmount(converted, AmountSign.Auto, wholeUnits = true)} по курсу на сегодня"

/** `в конвертах 820 000 ֏ · свободно 133 558 ֏` under the budget money of the accounts screen. */
internal fun equationLine(equation: BudgetEquation): String =
    "в конвертах ${formatAmount(equation.inEnvelopes, AmountSign.Auto, wholeUnits = true)} · " +
        "свободно ${formatAmount(equation.free, AmountSign.Auto, wholeUnits = true)}"

/** `Расходится на +2 150 ֏ — почему?`: the budget accounts minus envelopes and «Свободно». */
internal fun gapLine(gap: Money): String = "Расходится на ${formatAmount(gap, AmountSign.Explicit, wholeUnits = true)} — почему?"

internal val GAP_EXPLANATION = listOf(
    "Здесь деньги валютных счетов пересчитаны по курсу на сегодня, а бюджет считает каждую операцию по курсу на её дату. " +
        "Курс меняется — и разница растёт или тает сама. Распределять её не нужно.",
    "Без валютных счетов разницы быть не должно — сообщите о ней через «Ещё» → «Сообщить о проблеме».",
)

/**
 * The quiet line at the end of the accounts list: everything with deposits, loans and debts. `null` when it equals the
 * budget money — there is nothing off budget.
 */
internal fun capitalLine(summary: AccountsSummary): String? {
    val debts = summary.debts?.takeUnless { it.allSettled }
    if (summary.offBudget.items.isEmpty() && debts == null) return null
    val what = if (debts != null) "Всего со вкладами, кредитами и долгами" else "Всего со вкладами и кредитами"
    return "$what — ${formatAmount(summary.capital, AmountSign.Auto)}"
}
