package app.moneta.feature.operations.table.logic

import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.rates.Conversion
import app.moneta.feature.operations.feed.AMD
import app.moneta.feature.operations.feed.FeedRates
import app.moneta.feature.operations.feed.cafe
import app.moneta.feature.operations.feed.food
import app.moneta.feature.operations.feed.homeTag
import app.moneta.feature.operations.feed.meta
import app.moneta.feature.operations.feed.pizzeria
import app.moneta.feature.operations.feed.salary
import app.moneta.feature.operations.feed.taxi
import app.moneta.feature.operations.feed.today
import app.moneta.feature.operations.feed.tripTag
import kotlin.uuid.Uuid

internal val dollarRate: FeedRates = { money, target, _ -> Conversion.Converted(Money(money.amountMinor * 390, target), emptyList()) }
internal val noRate: FeedRates = { money, _, date -> Conversion.MissingRate(money.currency, date) }

internal fun refsWith(rates: FeedRates? = dollarRate, oneTimeRules: Set<RecurringOperationId> = emptySet()) = TableRefs(
    accounts = tableAccounts,
    categories = listOf(food, cafe, taxi, salary),
    payees = listOf(pizzeria, friend),
    tags = listOf(homeTag, tripTag),
    mainCurrency = AMD,
    rates = rates,
    authors = mapOf(meta.authorId to "Вера"),
    today = today,
    oneTimeRules = oneTimeRules,
)

internal fun operationId(number: Int) = OperationId(Uuid.fromLongs(7, number.toLong()))
