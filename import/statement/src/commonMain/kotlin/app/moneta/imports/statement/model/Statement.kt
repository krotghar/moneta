package app.moneta.imports.statement.model

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate

data class Statement(
    val fileName: String,
    val currency: CurrencyCode,
    val cardLast4: String?,
    val period: ClosedRange<LocalDate>,
    val opening: Money,
    val inflow: Money,
    /** Absolute value. */
    val outflow: Money,
    val closing: Money,
    val rows: List<StatementRow>,
    /** Data rows that were dropped because of a malformed number or date. */
    val skippedRows: Int = 0,
)

data class StatementRow(
    /** Position among the parsed rows, in file order. */
    val index: Int,
    val operationDate: LocalDate,
    val postingDate: LocalDate,
    /** In the card currency: credit is positive, debit is negative. */
    val amount: Money,
    /** Amount and currency of the purchase, only when the currency differs from the card currency. */
    val original: Money?,
    val rate: FixedDecimal?,
    val counterparty: String,
    val description: String,
    val isBankFee: Boolean,
) {
    val displayName: String
        get() {
            val cleaned = counterparty.trim().trimStart('*').trim()
            val lastSpace = cleaned.lastIndexOf(' ')
            val tail = cleaned.substring(lastSpace + 1)
            val withoutCode = if (tail.length >= MERCHANT_CODE_LENGTH && tail.all { it in '0'..'9' }) {
                cleaned.substring(0, maxOf(lastSpace, 0))
            } else {
                cleaned
            }
            return withoutCode.trim().ifEmpty { displayDetails }
        }

    val displayDetails: String
        get() = description.trim()
            .replace(CARD_MASK, "")
            .split('\\')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")

    private companion object {
        const val MERCHANT_CODE_LENGTH = 8
        val CARD_MASK = Regex("""^\d{4}\*+\d{4}""")
    }
}

sealed interface StatementParseResult {
    data class Parsed(val statement: Statement) : StatementParseResult
    data class Failed(val error: StatementError) : StatementParseResult
}

enum class StatementError { NOT_SPREADSHEET, NO_TRANSACTION_TABLE }
