package app.moneta.connector.accounts

import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.connector.tool.readTool
import app.moneta.core.model.money.Money
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val listAccounts = readTool(
    name = "list_accounts",
    title = "Счета и остатки",
    description = "Счета семьи с остатками на сегодня. Остаток — в валюте счёта; запланированные на будущее операции в него не входят.",
    input = { flag("include_archived", "Показать и архивные счета") },
) { args ->
    val asOf = today()
    val list = accounts.observeAccounts(args.flag("include_archived")).first()
    val balances = accounts.observeBalances(asOf).first().associate { it.accountId to it.balance }
    val items = list.map { account ->
        buildJsonObject {
            put("id", account.id.value.toString())
            put("name", cleanText(account.name))
            put("type", account.type.name.lowercase())
            put("currency", account.currency.value)
            put("balance", money(balances[account.id] ?: Money.zero(account.currency)))
            put("in_budget", account.inBudget)
            put("archived", account.archived)
        }
    }
    val mainCurrency = settings.observeBudgetSettings().first().mainCurrency
    buildJsonObject {
        put("as_of", asOf.toString())
        put("main_currency", mainCurrency?.value)
        boundedList("accounts", items)
    }
}

internal val accountTools = listOf(listAccounts)
