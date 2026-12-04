package app.moneta.imports.statement

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementError
import app.moneta.imports.statement.model.StatementParseResult
import app.moneta.imports.statement.model.StatementRow
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

private val purchaseRow = StatementRow(
    index = 0,
    operationDate = LocalDate(2026, 11, 5),
    postingDate = LocalDate(2026, 11, 6),
    amount = Money(-120_000, AMD),
    original = null,
    rate = null,
    counterparty = "*SHOP & CO 12345678",
    description = "4000********1234\\TERMINAL 1\\YEREVAN",
    isBankFee = false,
)
private val foreignRow = StatementRow(
    index = 1,
    operationDate = LocalDate(2026, 11, 10),
    postingDate = LocalDate(2026, 11, 12),
    amount = Money(-310_000, AMD),
    original = Money(799, USD),
    rate = FixedDecimal.parse("388.00"),
    counterparty = "TEST COFFEE",
    description = "4000********1234\\CAFE\\NEW YORK",
    isBankFee = false,
)
private val shortChargeRow = StatementRow(
    index = 2,
    operationDate = LocalDate(2026, 11, 15),
    postingDate = LocalDate(2026, 11, 15),
    amount = Money(-990_000, AMD),
    original = null,
    rate = null,
    counterparty = "BIG MARKET",
    description = "4000********1234\\MARKET 7\\YEREVAN",
    isBankFee = true,
)
private val smsRow = StatementRow(
    index = 3,
    operationDate = LocalDate(2026, 11, 20),
    postingDate = LocalDate(2026, 11, 20),
    amount = Money(-30_000, AMD),
    original = null,
    rate = null,
    counterparty = "SMS SERVICE",
    description = "4000********1234\\SMS",
    isBankFee = true,
)
private val salaryRow = StatementRow(
    index = 4,
    operationDate = LocalDate(2026, 11, 25),
    postingDate = LocalDate(2026, 11, 26),
    amount = Money(5_000_000, AMD),
    original = null,
    rate = null,
    counterparty = "SALARY ACME LLC",
    description = "4000********1234",
    isBankFee = false,
)

private val englishStatement = Statement(
    fileName = "statement.xls",
    currency = AMD,
    cardLast4 = "1234",
    period = LocalDate(2026, 11, 1)..LocalDate(2026, 11, 30),
    opening = Money(10_000_000, AMD),
    inflow = Money(5_000_000, AMD),
    outflow = Money(1_450_000, AMD),
    closing = Money(13_550_000, AMD),
    rows = listOf(purchaseRow, foreignRow, shortChargeRow, smsRow, salaryRow),
)

private val russianStatement = Statement(
    fileName = "statement.xls",
    currency = AMD,
    cardLast4 = "1234",
    period = LocalDate(2026, 11, 1)..LocalDate(2026, 11, 30),
    opening = Money(10_000_000, AMD),
    inflow = Money(5_000_000, AMD),
    outflow = Money(120_000, AMD),
    closing = Money(14_880_000, AMD),
    rows = listOf(purchaseRow, salaryRow.copy(index = 1)),
)

private val rowWithEmptyCounterparty = purchaseRow.copy(counterparty = "  *  ", description = "4000********1234\\SHOP")
private val rowWithoutMerchantCode = purchaseRow.copy(counterparty = "SHOP 1234567")
private val rowWithMaskOnly = purchaseRow.copy(counterparty = "", description = "4000********1234")
private val rowWithoutDetails = purchaseRow.copy(description = "4000********1234\\\\")

private val workbookWithOverflowingOpening =
    SYNTHETIC_RUS_ONLY_WORKBOOK.replace("+100,000.00", "+99999999999999999999.00")

private val workbookWithOnlyBadRows = SYNTHETIC_RUS_ONLY_WORKBOOK
    .replace("-1,200.00</Data></Cell><Cell ss:Index=\"10\">", "-12x00</Data></Cell><Cell ss:Index=\"10\">")
    .replace("+50,000.00</Data></Cell><Cell ss:Index=\"10\">", "+5x000</Data></Cell><Cell ss:Index=\"10\">")

class StatementParserTest {

    @Test
    fun `WHEN english sheet is present EXPECT full statement from it`() {
        // Prepare
        val expected = StatementParseResult.Parsed(englishStatement)

        // Do
        val actual = StatementParser.parse("statement.xls", SYNTHETIC_WORKBOOK)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only russian sheet is present EXPECT statement with currency from summary title`() {
        // Prepare
        val expected = StatementParseResult.Parsed(russianStatement)

        // Do
        val actual = StatementParser.parse("statement.xls", SYNTHETIC_RUS_ONLY_WORKBOOK)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is not a spreadsheet EXPECT NOT_SPREADSHEET`() {
        // Prepare
        val expected = StatementParseResult.Failed(StatementError.NOT_SPREADSHEET)

        // Do
        val actual = StatementParser.parse("statement.xls", NOT_XML_TEXT)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spreadsheet has no transaction table EXPECT NO_TRANSACTION_TABLE`() {
        // Prepare
        val expected = StatementParseResult.Failed(StatementError.NO_TRANSACTION_TABLE)

        // Do
        val actual = StatementParser.parse("statement.xls", WORKBOOK_WITHOUT_TABLE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row has a malformed amount EXPECT row skipped and counted`() {
        // Prepare
        val expected = StatementParseResult.Parsed(
            englishStatement.copy(
                rows = listOf(
                    foreignRow.copy(index = 0),
                    shortChargeRow.copy(index = 1),
                    smsRow.copy(index = 2),
                    salaryRow.copy(index = 3),
                ),
                skippedRows = 1,
            ),
        )

        // Do
        val actual = StatementParser.parse("statement.xls", SYNTHETIC_BAD_AMOUNT_WORKBOOK)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counterparty has code and stars EXPECT name without them`() {
        // Prepare
        val expected = "SHOP & CO"

        // Do
        val actual = purchaseRow.displayName

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN trailing token is shorter than eight digits EXPECT it kept in name`() {
        // Prepare
        val expected = "SHOP 1234567"

        // Do
        val actual = rowWithoutMerchantCode.displayName

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counterparty is empty EXPECT description details as name without mask and slashes`() {
        // Prepare
        val expected = "SHOP"

        // Do
        val actual = rowWithEmptyCounterparty.displayName

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN description starts with card mask EXPECT parts joined without mask`() {
        // Prepare
        val expected = "TERMINAL 1 · YEREVAN"

        // Do
        val actual = purchaseRow.displayDetails

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN description has only mask and separators EXPECT empty details`() {
        // Prepare
        val expected = ""

        // Do
        val actual = rowWithoutDetails.displayDetails

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counterparty and description details are empty EXPECT empty name without card mask`() {
        // Prepare
        val expected = ""

        // Do
        val actual = rowWithMaskOnly.displayName

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN summary value overflows EXPECT NO_TRANSACTION_TABLE instead of exception`() {
        // Prepare
        val expected = StatementParseResult.Failed(StatementError.NO_TRANSACTION_TABLE)

        // Do
        val actual = StatementParser.parse("statement.xls", workbookWithOverflowingOpening)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every data row is malformed EXPECT NO_TRANSACTION_TABLE`() {
        // Prepare
        val expected = StatementParseResult.Failed(StatementError.NO_TRANSACTION_TABLE)

        // Do
        val actual = StatementParser.parse("statement.xls", workbookWithOnlyBadRows)

        // Check
        assertEquals(expected, actual)
    }
}
