package app.moneytracker.feature.accounts.logic

import app.moneytracker.core.designsystem.mapping.categoryPath
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.model.operation.OperationDetails
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private val monthsGenitive = listOf(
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

/** Subtitle of an account row: `Карта · USD`, `Вклад · 9 %` (a deposit with terms), `Вклад · AMD` otherwise. */
internal fun accountSubtitle(account: Account): String {
    val tail = if (account.type == AccountType.DEPOSIT) percentText(account) else null
    return "${typeLabel(account.type)} · ${tail ?: account.currency.value}"
}

/** Subtitle of the account card: `Вклад · AMD · 9 % годовых · до декабря 2027`. */
internal fun cardSubtitle(account: Account): String {
    val terms = account.loanTerms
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

internal fun budgetFlagHint(inBudget: Boolean): String =
    if (inBudget) "Деньги счёта — в «Свободных» и конвертах" else "Счёт вне бюджета, только учёт баланса"

internal fun budgetFlagInfo(inBudget: Boolean): String = if (inBudget) {
    "Доходы на этот счёт попадут в «Свободно для распределения», расходы с него — в конверты категорий."
} else {
    "Перевод с бюджетного счёта сюда считается расходом бюджета. Доходы на этот счёт в «Свободные» не попадают."
}

/** `≈ 480 560 ֏ по курсу на сегодня`: the balance of a foreign currency account in the main currency. */
internal fun approxToday(converted: Money): String = "≈ ${formatAmount(converted, AmountSign.Auto, wholeUnits = true)} по курсу на сегодня"
