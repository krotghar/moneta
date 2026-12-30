package app.moneta.feature.widgets.ios

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.overspent
import app.moneta.core.designsystem.chart.compactAmountLabel
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.roundToWholeUnits
import app.moneta.core.designsystem.ios.IosColors
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.budget.ios.levelOf
import app.moneta.feature.widgets.AccountLine
import app.moneta.feature.widgets.PaceWidgetUi
import app.moneta.feature.widgets.paceInputOf
import app.moneta.feature.widgets.paceWidgetUi
import app.moneta.feature.widgets.widgetAmount
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlinx.serialization.Serializable

/**
 * What the iOS widgets show, ready to draw: they run in a process of their own, without this code and without the database. It holds
 * every day up to [until], so a widget turns the day and the month by itself. `Snapshot.swift` reads it: a new field there is optional,
 * an app just updated still has the old file.
 */
@Serializable
class WidgetSnapshot(
    val days: List<WidgetDay>,
    /** The end of the last day, in seconds since 1970: later the numbers are unknown. */
    val until: Long,
    /** The months of [days]; [WidgetDay.month] is a place here. */
    val months: List<WidgetMonth>,
    /** In the order of the app. */
    val envelopes: List<WidgetEnvelope>,
    /** The envelopes spent from most often, for a widget where none were chosen. */
    val favorites: List<String>,
    /** Of the budget, in the order of the app. */
    val accounts: List<WidgetAccount>,
    /** The other accounts, they follow in the app. */
    val outside: List<WidgetAccount>,
)

/** [from] — the start of the day, in seconds since 1970. */
@Serializable
class WidgetDay(val from: Long, val month: Int, val pace: WidgetPace? = null)

@Serializable
class WidgetPace(
    val days: String,
    val left: String,
    val perDay: String,
    val share: String,
    val spent: Float,
    val elapsed: Float,
    val over: Boolean,
    val spoken: String,
)

/** [free] has no minus when the money is [lacking]; it is `null` while the budget is not started. [zero] — nothing is free and nothing is lacking. */
@Serializable
class WidgetMonth(val free: String? = null, val lacking: Boolean, val overspent: String? = null, val spoken: String, val left: Map<String, WidgetLeft>, val zero: Boolean = false)

@Serializable
class WidgetLeft(val amount: String, val short: String, val over: Boolean, val level: Float, val spoken: String)

/** The colours are ARGB. */
@Serializable
class WidgetEnvelope(val id: String, val name: String, val group: String? = null, val symbol: String, val light: Long, val dark: Long)

@Serializable
class WidgetAccount(val id: String, val name: String, val symbol: String, val balance: String, val hidden: String, val negative: Boolean, val spoken: String)

/** [current] and [next] — the budgets of the month of [today] and of the one after it. */
internal fun widgetSnapshotOf(
    today: LocalDate,
    current: BudgetSnapshot,
    next: BudgetSnapshot,
    categories: List<Category>,
    accounts: List<AccountLine>,
    outside: List<AccountLine>,
): WidgetSnapshot {
    val byId = categories.associateBy { it.id }
    val shown = envelopesOf(categories)
    val months = listOf(current, next)
    val last = today.plus(1, DateTimeUnit.MONTH).yearMonth.lastDay
    val days = generateSequence(today) { day -> day.plus(1, DateTimeUnit.DAY).takeIf { it <= last } }.map { day ->
        val month = if (day.yearMonth == today.yearMonth) 0 else 1
        WidgetDay(day.startSeconds(), month, paceOf(months[month], day))
    }.toList()
    return WidgetSnapshot(
        days = days,
        until = last.plus(1, DateTimeUnit.DAY).startSeconds(),
        months = months.map { monthOf(it, shown) },
        envelopes = shown.map { envelopeOf(it, byId) },
        favorites = favoritesOf(current, shown),
        accounts = accounts.map(::accountOf),
        outside = outside.map(::accountOf),
    )
}

private fun LocalDate.startSeconds(): Long = atStartOfDayIn(AppCalendar.timeZone).epochSeconds

/** Where the money lies: a category with live subcategories only adds theirs up. */
private fun envelopesOf(categories: List<Category>): List<Category> {
    val live = categories.filter { !it.archived && !it.isSystem && it.kind != CategoryKind.INCOME }
    val groups = live.mapNotNullTo(mutableSetOf()) { it.parentId }
    return live.filter { it.id !in groups }
}

private fun BudgetSnapshot.active(): BudgetMonth.Active? = (this as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active

private fun monthOf(snapshot: BudgetSnapshot, shown: List<Category>): WidgetMonth {
    val month = snapshot.active() ?: return WidgetMonth(lacking = false, spoken = NOT_STARTED, left = emptyMap())
    val free = month.free.total
    val lacking = free.amountMinor < 0
    val freeText = formatAmount(if (lacking) -free else free, AmountSign.None)
    val over = month.overspent()
    val overText = if (over.isEmpty()) null else formatAmount(-over.sumOf { it.available.total.amountMinor }, month.mainCurrency, AmountSign.None)
    val envelopes = month.envelopes.associateBy { it.categoryId }
    return WidgetMonth(
        free = freeText,
        lacking = lacking,
        zero = free.amountMinor == 0L,
        overspent = overText,
        spoken = listOfNotNull(
            "${if (lacking) "Не хватает" else "Свободно"} ${spokenAmount(freeText)}",
            overText?.let { "перерасход ${spokenAmount(it)}" },
        ).joinToString(", "),
        left = shown.associate { category ->
            val zero = Money(0, month.mainCurrency)
            val envelope = envelopes[category.id]
            category.id.key() to leftOf(category.name, envelope?.available?.total ?: zero, envelope?.activity?.total ?: zero)
        },
    )
}

private fun leftOf(name: String, left: Money, activity: Money): WidgetLeft {
    val over = left.amountMinor < 0
    val words = if (over) "перерасход ${spokenAmount(formatAmount(-left, AmountSign.None))}" else "осталось ${spokenAmount(formatAmount(left, AmountSign.Auto))}"
    return WidgetLeft(formatAmount(left, AmountSign.Auto), compactAmountLabel(wholeUnits(left)), over, levelOf(left, activity), "$name, $words")
}

private fun wholeUnits(money: Money): Long {
    var unit = 1L
    repeat(CurrencyMinorUnits.of(money.currency)) { unit *= 10 }
    return roundToWholeUnits(money.amountMinor, money.currency) / unit
}

private fun paceOf(snapshot: BudgetSnapshot, day: LocalDate): WidgetPace? {
    val ui = paceWidgetUi(paceInputOf(snapshot, day), hidden = false) as? PaceWidgetUi.Data ?: return null
    return WidgetPace(
        days = ui.daysText,
        left = ui.leftAmount,
        perDay = ui.perDayShort,
        share = ui.share,
        spent = ui.spentFraction,
        elapsed = ui.elapsedFraction,
        over = ui.isOver,
        spoken = listOf("Темп месяца", ui.daysText, "${ui.leftLabel} ${spokenAmount(ui.leftAmount)}", ui.share).joinToString(", "),
    )
}

private fun envelopeOf(category: Category, byId: Map<CategoryId, Category>): WidgetEnvelope {
    val visual = categoryVisualOf(category, byId)
    return WidgetEnvelope(
        id = category.id.key(),
        name = category.name,
        group = category.parentId?.let(byId::get)?.name,
        symbol = visual.icon,
        light = IosColors.categoryArgb(visual.color, dark = false),
        dark = IosColors.categoryArgb(visual.color, dark = true),
    )
}

/** The accounts out of the budget, not archived. */
internal fun outsideLinesOf(accounts: List<Account>, balances: List<AccountBalance>): List<AccountLine> {
    val byId = balances.associate { it.accountId to it.balance }
    return accounts.filter { !it.archived && !it.inBudget }.map { AccountLine(it.id, it.name, it.type, byId[it.id] ?: it.startBalance) }
}

/** By the expenses of this month and the three before it. */
private fun favoritesOf(current: BudgetSnapshot, shown: List<Category>): List<String> {
    val months = (current as? BudgetSnapshot.Ready)?.let { it.previous + it.month }.orEmpty().filterIsInstance<BudgetMonth.Active>()
    val expenses = months.flatMap { it.envelopes }.groupBy({ it.categoryId }) { envelope ->
        envelope.activity.lines.count { it is BreakdownLine.OperationLine && it.kind == OperationKind.EXPENSE }
    }.mapValues { it.value.sum() }
    return shown.sortedByDescending { expenses[it.id] ?: 0 }.take(FAVORITES).map { it.id.key() }
}

private fun accountOf(line: AccountLine): WidgetAccount {
    val balance = formatAmount(line.balance, AmountSign.Auto)
    return WidgetAccount(
        id = line.id.value.toString(),
        name = line.name,
        symbol = line.type.iconName(),
        balance = balance,
        hidden = widgetAmount(line.balance, hidden = true),
        // A loan is below zero as it should be.
        negative = line.balance.amountMinor < 0 && line.type != AccountType.LOAN,
        spoken = spokenAmount(balance),
    )
}

private fun CategoryId.key(): String = value.toString()

private const val FAVORITES = 4
private const val NOT_STARTED = "Бюджет не начат"
