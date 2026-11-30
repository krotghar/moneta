package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff

internal fun instrumentCurrencies(diff: ZenmoneyDiff): Map<Int, CurrencyCode> =
    diff.instrument.mapNotNull { instrument ->
        val code = instrument.shortTitle.trim()
        val valid = code.length == 3 && code.all { it in 'A'..'Z' }
        if (valid) instrument.id to CurrencyCode(code) else null
    }.toMap()

/** Main currency of the owner: the user without `parent`. */
internal fun mainCurrency(diff: ZenmoneyDiff, currencies: Map<Int, CurrencyCode>): CurrencyCode? {
    val owner = diff.user.firstOrNull { it.parent == null } ?: return null
    return owner.currency?.let { currencies[it] }
}
