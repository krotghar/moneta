package app.moneytracker.feature.imports.ui.model

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.feature.imports.ui.text.ImportTexts
import app.moneytracker.feature.imports.ui.text.text
import app.moneytracker.imports.zenmoney.model.BalanceMismatch
import app.moneytracker.imports.zenmoney.model.EntityCounters
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.SkipReason
import app.moneytracker.imports.zenmoney.rates.RatesLoadResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val amd = CurrencyCode("AMD")
private val accountId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val emptyReport = ImportReport(emptyMap(), 0, emptyList(), null, emptyList())

class SummaryModelTest {

    @Test
    fun `WHEN report is empty EXPECT empty model`() {
        // Prepare
        val expected = SummaryModel(emptyList(), "0", emptyList(), emptyList())

        // Do
        val actual = summaryModel(emptyReport, emptyMap(), tokenSaveFailed = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN entity has only zero counters EXPECT it hidden`() {
        // Prepare
        val report = emptyReport.copy(
            entities = mapOf(EntityKind.ACCOUNT to EntityCounters(), EntityKind.LABEL to EntityCounters(created = 2)),
        )
        val expected = listOf("Метки")

        // Do
        val actual = summaryModel(report, emptyMap(), false).transferred.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several entities present EXPECT fixed entity order`() {
        // Prepare
        val report = emptyReport.copy(
            entities = EntityKind.entries.reversed().associateWith { EntityCounters(created = 1) },
        )
        val expected = listOf(
            "Счета", "Категории", "Метки", "Получатели", "Операции", "Бюджеты", "Регулярные операции",
        )

        // Do
        val actual = summaryModel(report, emptyMap(), false).transferred.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counters have updates unchanged and deleted here EXPECT details line`() {
        // Prepare
        val report = emptyReport.copy(
            entities = mapOf(EntityKind.ACCOUNT to EntityCounters(created = 3, updated = 2, unchanged = 5, deletedHere = 1)),
        )
        val expected = TransferredRow(
            "Счета",
            "обновлено 2 · без изменений 5 · вы удалили здесь — не восстановлено 1",
            "3",
        )

        // Do
        val actual = summaryModel(report, emptyMap(), false).transferred.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reference allocations exist EXPECT them in budgets details`() {
        // Prepare
        val report = emptyReport.copy(
            entities = mapOf(EntityKind.ALLOCATION to EntityCounters(created = 10)),
            referenceAllocations = 4,
        )
        val expected = "из них справочно 4 (прошлые месяцы)"

        // Do
        val actual = summaryModel(report, emptyMap(), false).transferred.single().details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skip reasons exist EXPECT groups by entity with larger counts first`() {
        // Prepare
        val report = emptyReport.copy(
            entities = mapOf(
                EntityKind.OPERATION to EntityCounters(
                    skipped = mapOf(SkipReason.INVALID_AMOUNT to 2, SkipReason.UNKNOWN_INSTRUMENT to 9),
                ),
                EntityKind.ACCOUNT to EntityCounters(skipped = mapOf(SkipReason.ACCOUNT_KEPT_LOCAL to 1)),
            ),
        )
        val expected = listOf(
            SkippedGroup("Счета", listOf(SkippedRow(SkipReason.ACCOUNT_KEPT_LOCAL.text(EntityKind.ACCOUNT), "1"))),
            SkippedGroup(
                "Операции",
                listOf(
                    SkippedRow(SkipReason.UNKNOWN_INSTRUMENT.text(EntityKind.OPERATION), "9"),
                    SkippedRow(SkipReason.INVALID_AMOUNT.text(EntityKind.OPERATION), "2"),
                ),
            ),
        )

        // Do
        val actual = summaryModel(report, emptyMap(), false).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skip reasons exist EXPECT total of skipped`() {
        // Prepare
        val report = emptyReport.copy(
            entities = mapOf(
                EntityKind.OPERATION to EntityCounters(skipped = mapOf(SkipReason.INVALID_AMOUNT to 2)),
                EntityKind.ACCOUNT to EntityCounters(skipped = mapOf(SkipReason.ACCOUNT_KEPT_LOCAL to 1)),
            ),
        )
        val expected = "3"

        // Do
        val actual = summaryModel(report, emptyMap(), false).skippedTotal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations lost category EXPECT notice and not a skip`() {
        // Prepare
        val report = emptyReport.copy(
            entities = mapOf(
                EntityKind.OPERATION to EntityCounters(created = 5, skipped = mapOf(SkipReason.CATEGORY_DELETED_LOCALLY to 7)),
            ),
        )
        val expected = Pair(
            listOf(SummaryNotice(NoticeKind.WARNING, ImportTexts.SUMMARY_OPERATIONS_WITHOUT_CATEGORY, count = "7")),
            emptyList<SkippedGroup>(),
        )

        // Do
        val model = summaryModel(report, emptyMap(), false)
        val actual = Pair(model.notices, model.skipped)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates loaded EXPECT rates row`() {
        // Prepare
        val report = emptyReport.copy(ratesResult = RatesLoadResult.Loaded)
        val expected = TransferredRow("Курсы валют", "история загружена", null)

        // Do
        val actual = summaryModel(report, emptyMap(), false).transferred.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates unavailable EXPECT warning notice`() {
        // Prepare
        val report = emptyReport.copy(ratesResult = RatesLoadResult.Unavailable)
        val expected = listOf(SummaryNotice(NoticeKind.WARNING, ImportTexts.SUMMARY_RATES_UNAVAILABLE))

        // Do
        val actual = summaryModel(report, emptyMap(), false).notices

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates result is absent EXPECT no rates row and no notice`() {
        // Prepare
        val expected = Pair(emptyList<TransferredRow>(), emptyList<SummaryNotice>())

        // Do
        val model = summaryModel(emptyReport, emptyMap(), false)
        val actual = Pair(model.transferred, model.notices)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN warnings reported EXPECT notices with counts`() {
        // Prepare
        val report = emptyReport.copy(
            warnings = listOf(
                ImportWarning(ImportWarningKind.AMOUNTS_ROUNDED, count = 3),
                ImportWarning(ImportWarningKind.LOAN_TERMS_INCOMPLETE),
            ),
        )
        val expected = listOf(
            SummaryNotice(NoticeKind.WARNING, ImportWarningKind.AMOUNTS_ROUNDED.text(), count = "3"),
            SummaryNotice(NoticeKind.WARNING, ImportWarningKind.LOAN_TERMS_INCOMPLETE.text()),
        )

        // Do
        val actual = summaryModel(report, emptyMap(), false).notices

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance mismatches with known account EXPECT account name and both amounts`() {
        // Prepare
        val report = emptyReport.copy(
            balanceMismatches = listOf(BalanceMismatch(accountId, Money(1_000_00, amd), Money(-50_00, amd))),
        )
        val expected = SummaryNotice(
            NoticeKind.BALANCE_MISMATCH,
            "Card A",
            "в Дзен-мани 1\u2009\u2060000 ֏ · здесь −50 ֏",
        )

        // Do
        val actual = summaryModel(report, mapOf(accountId to "Card A"), false).notices.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance mismatches with unknown account EXPECT placeholder name`() {
        // Prepare
        val report = emptyReport.copy(
            balanceMismatches = listOf(BalanceMismatch(accountId, Money(0, amd), Money(0, amd))),
        )
        val expected = ImportTexts.ACCOUNT_WITHOUT_NAME

        // Do
        val actual = summaryModel(report, emptyMap(), false).notices.single().text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counters are large EXPECT thousands grouped everywhere`() {
        // Prepare
        val report = emptyReport.copy(
            entities = mapOf(
                EntityKind.OPERATION to EntityCounters(
                    created = 14_930,
                    updated = 1_200,
                    skipped = mapOf(SkipReason.INVALID_AMOUNT to 2_500, SkipReason.CATEGORY_DELETED_LOCALLY to 3_000),
                ),
            ),
            warnings = listOf(ImportWarning(ImportWarningKind.AMOUNTS_ROUNDED, count = 1_234)),
        )
        val thousands = "\u2009\u2060"
        val expected = listOf(
            "14${thousands}930", "обновлено 1${thousands}200", "2${thousands}500", "2${thousands}500", "3${thousands}000", "1${thousands}234",
        )

        // Do
        val model = summaryModel(report, emptyMap(), false)
        val row = model.transferred.single()
        val actual = listOf(
            row.created, row.details, model.skipped.single().rows.single().count, model.skippedTotal,
            model.notices[0].count, model.notices[1].count,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token was not saved EXPECT warning notice`() {
        // Prepare
        val expected = listOf(SummaryNotice(NoticeKind.WARNING, ImportTexts.SUMMARY_TOKEN_NOT_SAVED))

        // Do
        val actual = summaryModel(emptyReport, emptyMap(), tokenSaveFailed = true).notices

        // Check
        assertEquals(expected, actual)
    }
}
