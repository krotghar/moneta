package app.moneta.imports.statement

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementError
import app.moneta.imports.statement.model.StatementParseResult
import app.moneta.imports.statement.model.StatementRow
import app.moneta.imports.statement.xml.Sheet
import app.moneta.imports.statement.xml.SheetRow
import app.moneta.imports.statement.xml.SpreadsheetXml
import kotlinx.datetime.LocalDate

/** Reads a bank statement saved as SpreadsheetML (`.xls` that is really XML). */
object StatementParser {

    fun parse(fileName: String, text: String): StatementParseResult {
        val sheets = SpreadsheetXml.parse(text)
        if (sheets.isEmpty()) return StatementParseResult.Failed(StatementError.NOT_SPREADSHEET)
        val ordered = SHEET_PRIORITY.mapNotNull { name -> sheets.firstOrNull { it.name.trim().equals(name, true) } } +
            sheets.filter { sheet -> SHEET_PRIORITY.none { it.equals(sheet.name.trim(), true) } }
        for (sheet in ordered) {
            val statement = parseSheet(fileName, sheet)
            if (statement != null) return StatementParseResult.Parsed(statement)
        }
        return StatementParseResult.Failed(StatementError.NO_TRANSACTION_TABLE)
    }

    private fun parseSheet(fileName: String, sheet: Sheet): Statement? {
        val currency = findCurrency(sheet) ?: return null
        val summary = findSummary(sheet, currency) ?: return null
        val period = summary.period ?: findPeriod(sheet) ?: return null

        val rows = mutableListOf<StatementRow>()
        var skipped = 0
        for (sheetRow in sheet.rows) {
            val cells = sheetRow.cells
            if (!isDate(cells[COL_OPERATION_DATE]) || !isDate(cells[COL_POSTING_DATE])) continue
            if (cells[COL_CREDIT] == null && cells[COL_DEBIT] == null) continue
            val operationDate = cells[COL_OPERATION_DATE]?.let(::parseDate)
            val postingDate = cells[COL_POSTING_DATE]?.let(::parseDate)
            val row = if (operationDate == null || postingDate == null) {
                null
            } else {
                parseRow(sheetRow, rows.size, operationDate, postingDate, currency)
            }
            if (row == null) skipped++ else rows.add(row)
        }
        if (rows.isEmpty()) return null

        return Statement(
            fileName = fileName,
            currency = currency,
            cardLast4 = findCardLast4(sheet),
            period = period,
            opening = summary.opening,
            inflow = summary.inflow,
            outflow = summary.outflow,
            closing = summary.closing,
            rows = rows,
            skippedRows = skipped,
        )
    }

    private fun parseRow(
        sheetRow: SheetRow,
        index: Int,
        operationDate: LocalDate,
        postingDate: LocalDate,
        currency: CurrencyCode,
    ): StatementRow? {
        val cells = sheetRow.cells
        val credit = cells[COL_CREDIT]
        val debit = cells[COL_DEBIT]
        return try {
            val amount = if (credit != null) {
                absolute(Money.ofDecimal(cleanNumber(credit), currency))
            } else {
                -absolute(Money.ofDecimal(cleanNumber(debit.orEmpty()), currency))
            }
            val rowCurrency = cells[COL_CURRENCY]?.trim()?.uppercase()?.let { CurrencyCode(it) }
            val operationAmount = cells[COL_OPERATION_AMOUNT]
            val original = if (rowCurrency != null && rowCurrency != currency && operationAmount != null) {
                absolute(Money.ofDecimal(cleanNumber(operationAmount), rowCurrency))
            } else {
                null
            }
            val rate = cells[COL_RATE]?.let { FixedDecimal.parse(cleanNumber(it)) }
            val counterparty = cells[COL_COUNTERPARTY].orEmpty()
            val sameCurrencyOperation = if (rowCurrency == currency && operationAmount != null) {
                absolute(Money.ofDecimal(cleanNumber(operationAmount), currency))
            } else {
                null
            }
            val shortCharge = credit == null && sameCurrencyOperation != null &&
                absolute(amount).amountMinor < sameCurrencyOperation.amountMinor
            val smsFee = counterparty.trim().trimStart('*').trim().startsWith("SMS", ignoreCase = true)
            StatementRow(
                index = index,
                operationDate = operationDate,
                postingDate = postingDate,
                amount = amount,
                original = original,
                rate = rate,
                counterparty = counterparty,
                description = cells[COL_DESCRIPTION].orEmpty(),
                isBankFee = shortCharge || smsFee,
            )
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private class Summary(
        val opening: Money,
        val inflow: Money,
        val outflow: Money,
        val closing: Money,
        val period: ClosedRange<LocalDate>?,
    )

    private fun findSummary(sheet: Sheet, currency: CurrencyCode): Summary? {
        for ((position, labelRow) in sheet.rows.withIndex()) {
            val openingCell = labelRow.cells.entries.firstOrNull { startsWithAny(it.value, OPENING_LABELS) } ?: continue
            val valueRow = sheet.rows.getOrNull(position + 1) ?: continue
            fun valueAt(labels: List<String>): Money? {
                val column = labelRow.cells.entries.firstOrNull { startsWithAny(it.value, labels) }?.key ?: return null
                val raw = valueRow.cells[column] ?: return null
                return try {
                    Money.ofDecimal(cleanNumber(raw), currency)
                } catch (_: NumberFormatException) {
                    null
                } catch (_: ArithmeticException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            val opening = valueAt(OPENING_LABELS) ?: continue
            val inflow = valueAt(INFLOW_LABELS) ?: continue
            val outflow = valueAt(OUTFLOW_LABELS) ?: continue
            val closing = valueAt(CLOSING_LABELS) ?: continue
            val closingText = labelRow.cells.values.firstOrNull { startsWithAny(it, CLOSING_LABELS) }
            val from = parseLabelDate(openingCell.value)
            val to = closingText?.let(::parseLabelDate)
            return Summary(
                opening = opening,
                inflow = absolute(inflow),
                outflow = absolute(outflow),
                closing = closing,
                period = if (from != null && to != null && from <= to) from..to else null,
            )
        }
        return null
    }

    private fun findCurrency(sheet: Sheet): CurrencyCode? {
        for (row in sheet.rows) {
            for ((column, text) in row.cells) {
                if (startsWithAny(text, CURRENCY_LABELS)) {
                    val value = text.substringAfter(':').trim().ifEmpty { nextCell(row, column) }
                    val code = value?.trim()?.split(' ')?.firstOrNull()?.uppercase()
                    if (code != null && code.length == CURRENCY_LENGTH && code.all { it in 'A'..'Z' }) {
                        return CurrencyCode(code)
                    }
                }
            }
        }
        for (row in sheet.rows) {
            for (text in row.cells.values) {
                if (normalize(text).startsWith(SUMMARY_TITLE)) {
                    val match = SUMMARY_CURRENCY.find(text) ?: continue
                    return CurrencyCode(match.groupValues[1])
                }
            }
        }
        return null
    }

    private fun findPeriod(sheet: Sheet): ClosedRange<LocalDate>? {
        for (row in sheet.rows) {
            val label = row.cells.entries.firstOrNull { startsWithAny(it.value, PERIOD_LABELS) } ?: continue
            val text = row.cells.filterKeys { it >= label.key }.values.joinToString(" ")
            val match = PERIOD_RANGE.find(text) ?: continue
            val from = parseDate(match.groupValues[1]) ?: continue
            val to = parseDate(match.groupValues[2]) ?: continue
            if (from <= to) return from..to
        }
        return null
    }

    private fun findCardLast4(sheet: Sheet): String? {
        for (row in sheet.rows) {
            val label = row.cells.entries.firstOrNull { startsWithAny(it.value, CARD_LABELS) } ?: continue
            val value = row.cells.filterKeys { it > label.key }.entries.minByOrNull { it.key }?.value
                ?: label.value.substringAfter(':')
            return CARD_TAIL.find(value.trim())?.groupValues?.get(1)
        }
        return null
    }

    private fun nextCell(row: SheetRow, column: Int): String? =
        row.cells.filterKeys { it > column }.entries.minByOrNull { it.key }?.value

    private fun startsWithAny(text: String, labels: List<String>): Boolean {
        val normalized = normalize(text)
        return labels.any { normalized.startsWith(it) }
    }

    private fun normalize(text: String): String = text.trim().replace(WHITESPACE, " ").lowercase()

    private fun cleanNumber(text: String): String = text.trim().replace(",", "").replace(" ", "")

    private fun absolute(money: Money): Money = if (money.amountMinor < 0) -money else money

    private fun isDate(text: String?): Boolean = text != null && DATE.matches(text.trim())

    private fun parseDate(text: String): LocalDate? {
        val match = DATE.matchEntire(text.trim()) ?: return null
        return try {
            LocalDate(match.groupValues[3].toInt(), match.groupValues[2].toInt(), match.groupValues[1].toInt())
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parseLabelDate(label: String): LocalDate? =
        LABEL_DATE.find(label)?.groupValues?.get(1)?.let(::parseDate)

    private const val COL_OPERATION_DATE = 1
    private const val COL_OPERATION_AMOUNT = 2
    private const val COL_CURRENCY = 3
    private const val COL_CREDIT = 4
    private const val COL_DEBIT = 6
    private const val COL_RATE = 8
    private const val COL_POSTING_DATE = 10
    private const val COL_COUNTERPARTY = 14
    private const val COL_DESCRIPTION = 15
    private const val CURRENCY_LENGTH = 3

    private val SHEET_PRIORITY = listOf("Account ENG", "Account RUS")
    private val OPENING_LABELS = listOf("opening balance (on", "входящий баланс (на")
    private val CLOSING_LABELS = listOf("closing balance (on", "исходящий баланс (на")
    private val INFLOW_LABELS = listOf("inflow (total)", "сумма зачисл")
    private val OUTFLOW_LABELS = listOf("outflow (total)", "сумма списан")
    private val CURRENCY_LABELS = listOf("account currency:", "валюта счета:")
    private val PERIOD_LABELS = listOf("statement period:", "отчетный период:")
    private val CARD_LABELS = listOf("main card number:", "номер основной карты:")
    private const val SUMMARY_TITLE = "account summary"

    private val WHITESPACE = Regex("""\s+""")
    private val DATE = Regex("""(\d{2})\.(\d{2})\.(\d{4})""")
    private val LABEL_DATE = Regex("""\(\s*(?:on|на)\s+(\d{2}\.\d{2}\.\d{4})\s*\)""", RegexOption.IGNORE_CASE)
    private val PERIOD_RANGE = Regex("""(\d{2}\.\d{2}\.\d{4})\s*-\s*(\d{2}\.\d{2}\.\d{4})""")
    private val SUMMARY_CURRENCY = Regex("""\(\s*([A-Z]{3})\s*\)""")
    private val CARD_TAIL = Regex("""(\d{4})\s*$""")
}
