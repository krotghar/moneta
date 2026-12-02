package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails

private const val RECENT_LIMIT = 3

/** Currencies of the «Валюта операции» sheet: all the official rates of the Central Bank of Armenia cover. */
internal val ENTRY_CURRENCIES: List<Pair<CurrencyCode, String>> = listOf(
    CurrencyCode("USD") to "доллар США",
    CurrencyCode("EUR") to "евро",
    CurrencyCode("RUB") to "российский рубль",
    CurrencyCode("GEL") to "грузинский лари",
    CurrencyCode("GBP") to "фунт стерлингов",
    CurrencyCode("CHF") to "швейцарский франк",
    CurrencyCode("CNY") to "китайский юань",
    CurrencyCode("JPY") to "японская иена",
    CurrencyCode("KZT") to "казахстанский тенге",
    CurrencyCode("UAH") to "украинская гривна",
    CurrencyCode("TRY") to "турецкая лира",
    CurrencyCode("AED") to "дирхам ОАЭ",
    CurrencyCode("AMD") to "армянский драм",
)

internal data class CurrencySheetRow(
    val code: CurrencyCode,
    val avatar: String,
    val caption: String,
    val selected: Boolean,
)

/** Foreign currencies of the latest operations with an original amount, the newest first, without repeats. */
internal fun recentCurrencies(operations: List<Operation>, accountCurrency: CurrencyCode): List<CurrencyCode> =
    operations
        .mapNotNull { operation ->
            val original = when (val details = operation.details) {
                is OperationDetails.Expense -> details.original
                is OperationDetails.Income -> details.original
                else -> null
            }
            original?.let { operation to it.currency }
        }
        .sortedWith(compareByDescending<Pair<Operation, CurrencyCode>> { it.first.date }.thenByDescending { it.first.meta.createdAt })
        .map { it.second }
        .filter { it != accountCurrency }
        .distinct()
        .take(RECENT_LIMIT)

/** Rows of the sheet: the account currency, then the recent ones, then the rest of [ENTRY_CURRENCIES]. */
internal fun currencySheet(accountCurrency: CurrencyCode, recent: List<CurrencyCode>, selected: CurrencyCode): List<CurrencySheetRow> {
    val names = ENTRY_CURRENCIES.toMap()
    fun row(code: CurrencyCode, caption: String) = CurrencySheetRow(code, currencySymbol(code), caption, code == selected)
    val recentCodes = recent.filter { it != accountCurrency }.distinct().take(RECENT_LIMIT)
    val rest = ENTRY_CURRENCIES.map { it.first }.filter { it != accountCurrency && it !in recentCodes }
    return buildList {
        add(row(accountCurrency, "валюта счёта — одна сумма"))
        recentCodes.forEach { code -> add(row(code, names[code]?.let { "$it · недавняя" } ?: code.value)) }
        rest.forEach { code -> add(row(code, names.getValue(code))) }
    }
}
