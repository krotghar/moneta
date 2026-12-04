package app.moneta.feature.reconcile.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementRow
import app.moneta.imports.statement.reconcile.MatchedPair
import app.moneta.imports.statement.reconcile.MissingOperation
import app.moneta.imports.statement.reconcile.MissingRow
import app.moneta.imports.statement.reconcile.Reconciliation
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 12, 1)

private const val THIN = " ⁠"
private const val NBSP = " "
private const val MINUS = "−"

private val meta = RecordMeta(Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), null, AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")))
private val accountId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val card = Account(accountId, "Карта", AccountType.CARD, AMD, true, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta)
private val taxiId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000b1"))
private val taxi = Category(taxiId, null, "Такси", CategoryKind.EXPENSE, false, false, 1, "local_taxi", null, meta)
private val lookups = ReconcileLookups(listOf(card), listOf(taxi), emptyList(), today)

private fun amd(drams: Long) = Money(drams * 100, AMD)

private val period = LocalDate(2026, 11, 1)..LocalDate(2026, 11, 30)

private val rowSameDay = StatementRow(
    index = 0, operationDate = LocalDate(2026, 11, 21), postingDate = LocalDate(2026, 11, 21), amount = amd(-9_400),
    original = null, rate = null, counterparty = "TAXI SERVICE 12345678", description = "", isBankFee = false,
)
private val rowPostedLater = rowSameDay.copy(
    index = 1, operationDate = LocalDate(2026, 11, 28), postingDate = LocalDate(2026, 11, 29), amount = amd(-4_500),
    counterparty = "COFFEE HOUSE",
)
private val rowFee = rowSameDay.copy(
    index = 2, operationDate = LocalDate(2026, 11, 1), postingDate = LocalDate(2026, 11, 1), amount = amd(-500),
    counterparty = "SMS SERVICE", isBankFee = true,
)
private val rowForeign = rowSameDay.copy(
    index = 3, operationDate = LocalDate(2026, 11, 5), postingDate = LocalDate(2026, 11, 5), amount = amd(-3_100),
    original = Money(799, USD), rate = FixedDecimal.parse("388"), counterparty = "VIDEO SERVICE",
)

private fun statement(closing: Money) = Statement(
    fileName = "statement.xls", currency = AMD, cardLast4 = "4821", period = period,
    opening = amd(365_200), inflow = amd(650_000), outflow = amd(602_350), closing = closing,
    rows = listOf(rowSameDay, rowPostedLater, rowFee, rowForeign),
)

private val taxiOperation = Operation(
    id = OperationId(Uuid.parse("00000000-0000-0000-0000-0000000000d1")),
    date = LocalDate(2026, 11, 21),
    details = OperationDetails.Expense(accountId, 900_000, taxiId, null),
    comment = null, tagIds = emptySet(), recurringOperationId = null, originalPayee = null, externalRef = null, meta = meta,
)
private val lateOperation = taxiOperation.copy(
    id = OperationId(Uuid.parse("00000000-0000-0000-0000-0000000000d2")),
    date = LocalDate(2026, 11, 30),
    details = OperationDetails.Expense(accountId, 1_840_000, null, null),
)

private fun reconciliation(
    missingInApp: List<MissingRow> = emptyList(),
    missingInStatement: List<MissingOperation> = emptyList(),
    matched: List<MatchedPair> = emptyList(),
) = Reconciliation(missingInApp, missingInStatement, matched, amd(0), amd(0))

class ReconcileUiMapperTest {

    @Test
    fun `WHEN rows have equal dates, later posting and a bank fee EXPECT subtitles and icons by kind`() {
        // Prepare
        val missing = listOf(rowSameDay, rowPostedLater, rowFee).map { MissingRow(it, null) }
        val expected = listOf(
            MissingAppRowUi(0, "TAXI SERVICE", "21 ноя", "$MINUS" + "9${THIN}400$NBSP֏", "receipt_long", null),
            MissingAppRowUi(1, "COFFEE HOUSE", "28 ноя · списано 29 ноя", "$MINUS" + "4${THIN}500$NBSP֏", "receipt_long", null),
            MissingAppRowUi(2, "SMS SERVICE", "1 ноя · комиссия банка", "$MINUS" + "500$NBSP֏", "account_balance", null),
        )

        // Do
        val actual = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(missingInApp = missing), amd(399_850), lookups, ReconcileTab.MissingApp, false,
        ).missingApp.rows

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row has a similar operation EXPECT the hint with the category amount and date`() {
        // Prepare
        val missing = listOf(MissingRow(rowSameDay, taxiOperation))
        val expected = "Похоже на «Такси» $MINUS" + "9${THIN}000$NBSP֏ от 21 ноя — связать?"

        // Do
        val actual = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(missingInApp = missing), amd(399_850), lookups, ReconcileTab.MissingApp, false,
        ).missingApp.rows.single().hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the statement balance is bigger EXPECT the difference with the direction`() {
        // Prepare
        val expected = SummaryUi(
            statementLabel = "Остаток по выписке на 30 ноя",
            statementAmount = "412${THIN}850$NBSP֏",
            appLabel = "В приложении на 30 ноя",
            appAmount = "399${THIN}850$NBSP֏",
            differenceLabel = "Разница",
            differenceAmount = "13${THIN}000$NBSP֏",
            balanced = false,
            caption = "В выписке больше на 13${THIN}000$NBSP֏. Сойдётся, когда разберёте строки ниже.",
        )

        // Do
        val actual = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(), amd(399_850), lookups, ReconcileTab.MissingApp, false,
        ).summary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the app balance is bigger EXPECT the caption says so`() {
        // Prepare
        val expected = "В приложении больше на 1${THIN}000$NBSP֏. Сойдётся, когда разберёте строки ниже."

        // Do
        val actual = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(), amd(413_850), lookups, ReconcileTab.MissingApp, false,
        ).summary.caption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the balances are equal EXPECT the balanced summary without a caption`() {
        // Prepare
        val expected = SummaryUi(
            statementLabel = "Остаток по выписке на 30 ноя",
            statementAmount = "412${THIN}850$NBSP֏",
            appLabel = "В приложении на 30 ноя",
            appAmount = "412${THIN}850$NBSP֏",
            differenceLabel = "Остаток сходится",
            differenceAmount = "0$NBSP֏",
            balanced = true,
            caption = null,
        )

        // Do
        val actual = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(), amd(412_850), lookups, ReconcileTab.MissingApp, false,
        ).summary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is in the last days of the period EXPECT the not posted yet note and the header total`() {
        // Prepare
        val missing = listOf(MissingOperation(lateOperation, Money(-1_840_000, AMD), true, null))
        val expected = MissingStatementTab(
            header = "Есть в приложении, нет в выписке · 0$NBSP֏",
            rows = listOf(
                OperationUi(
                    id = lateOperation.id,
                    title = "Без категории",
                    subtitle = "30 ноя · возможно, ещё не списано",
                    avatar = OperationAvatar.Category("help", CategoryColor.Graphite),
                    amount = Money(1_840_000, AMD),
                    amountKind = AmountKind.Expense,
                    signedAmount = "$MINUS" + "18${THIN}400$NBSP֏",
                    reconciled = false,
                ),
            ),
        )

        // Do
        val actual = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(missingInStatement = missing), amd(399_850), lookups, ReconcileTab.MissingStatement, false,
        ).missingStatement

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a foreign row is matched EXPECT the subtitle with the original amount and the rate`() {
        // Prepare
        val pair = MatchedPair(rowForeign, taxiOperation.copy(date = LocalDate(2026, 11, 5), details = OperationDetails.Expense(accountId, 310_000, taxiId, null)))
        val expected = "5 ноя · 7,99${NBSP}$ по курсу 388,00"

        // Do
        val actual = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(matched = listOf(pair)), amd(399_850), lookups, ReconcileTab.Matched, false,
        ).matched.rows.single().subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all matched operations are marked EXPECT the header says so and nothing is pending`() {
        // Prepare
        val pair = MatchedPair(rowSameDay, taxiOperation.copy(reconciled = true))
        val expected = Pair("Совпали по сумме и дате (±3 дня). Отмечены в ленте ✓.", emptySet<OperationId>())

        // Do
        val matched = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(matched = listOf(pair)), amd(399_850), lookups, ReconcileTab.Matched, false,
        ).matched
        val actual = matched.header to matched.pendingIds

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than five operations are matched EXPECT five shown and the rest counted`() {
        // Prepare
        val pairs = (0 until 7).map { MatchedPair(rowSameDay, taxiOperation.copy(id = OperationId(Uuid.fromLongs(0, it.toLong() + 1)))) }
        val expected = Pair(5, 2)

        // Do
        val matched = ReconcileUiMapper.result(
            statement(amd(412_850)), card, reconciliation(matched = pairs), amd(399_850), lookups, ReconcileTab.Matched, false,
        ).matched
        val actual = matched.rows.size to matched.hiddenCount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the period is inside one month or across two EXPECT the short and the full texts`() {
        // Prepare
        val expected = listOf("1 – 30 ноября 2026", "28 октября – 30 ноября")

        // Do
        val actual = listOf(
            ReconcileUiMapper.periodText(period, withYear = true),
            ReconcileUiMapper.periodText(LocalDate(2026, 10, 28)..LocalDate(2026, 11, 30), withYear = false),
        )

        // Check
        assertEquals(expected, actual)
    }
}
