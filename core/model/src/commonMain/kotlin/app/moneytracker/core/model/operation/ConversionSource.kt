package app.moneytracker.core.model.operation

/**
 * Where the amount in the account currency of a foreign-currency operation came from: a bank rate (card or non-cash),
 * the official rate, the market rate, the user's own figure, or an import that brought the actual amounts.
 */
enum class ConversionSource { BANK_CARD, BANK_NONCASH, CBA, MARKET, MANUAL, IMPORT }
