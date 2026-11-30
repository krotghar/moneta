package app.moneytracker.feature.imports.preview

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.feature.imports.FetchErrorUi
import app.moneytracker.feature.imports.ImportFailure
import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.imports.zenmoney.model.BalanceMismatch
import app.moneytracker.imports.zenmoney.model.EntityCounters
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.ImportStage
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.RecurringCandidate
import app.moneytracker.imports.zenmoney.model.SkipReason
import app.moneytracker.imports.zenmoney.rates.RatesLoadResult
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

/** One screen state for a snapshot. All data is made up; nothing here comes from a real account. */
internal class PreviewState(
    val name: String,
    val state: ImportUiState,
    val tokenText: String = "",
    val tokenSaveFailed: Boolean = false,
    /** Height in dp: the summary is a long list. */
    val heightDp: Int = 844,
)

private val amd = CurrencyCode("AMD")
private val usd = CurrencyCode("USD")

private fun amd(units: Long) = Money(units * 100, amd)

private val rules = listOf(
    RecurringCandidate(
        zenId = "r1", kind = OperationKind.EXPENSE, amount = amd(180_000), accountName = "Основная карта",
        categoryName = "Аренда", payeeName = "Арендодатель", unit = PeriodUnit.MONTH, step = 1,
        startDate = LocalDate(2026, 3, 1), alreadyImported = false,
    ),
    RecurringCandidate(
        zenId = "r2", kind = OperationKind.EXPENSE, amount = amd(4_500), accountName = "Основная карта",
        categoryName = "Интернет", payeeName = null, unit = PeriodUnit.MONTH, step = 1,
        startDate = LocalDate(2026, 3, 12), alreadyImported = false,
    ),
    RecurringCandidate(
        zenId = "r3", kind = OperationKind.INCOME, amount = amd(450_000), accountName = "Зарплатная карта",
        categoryName = "Зарплата", payeeName = null, unit = PeriodUnit.MONTH, step = 1,
        startDate = LocalDate(2026, 3, 25), alreadyImported = true,
    ),
    RecurringCandidate(
        zenId = "r4", kind = OperationKind.EXPENSE, amount = Money(999, usd), accountName = "Карта в долларах",
        categoryName = "Подписки", payeeName = "Музыкальный сервис", unit = PeriodUnit.MONTH, step = 1,
        startDate = LocalDate(2026, 3, 5), alreadyImported = false,
    ),
    RecurringCandidate(
        zenId = "r5", kind = OperationKind.TRANSFER, amount = amd(50_000), accountName = "Основная карта",
        categoryName = null, payeeName = null, unit = PeriodUnit.WEEK, step = 1,
        startDate = LocalDate(2026, 3, 2), alreadyImported = false,
    ),
    RecurringCandidate(
        zenId = "r6", kind = OperationKind.EXPENSE, amount = amd(12_000), accountName = "Наличные",
        categoryName = "Спорт", payeeName = null, unit = PeriodUnit.WEEK, step = 2,
        startDate = LocalDate(2026, 3, 4), alreadyImported = false,
    ),
    RecurringCandidate(
        zenId = "r7", kind = OperationKind.EXPENSE, amount = amd(95_000), accountName = "Основная карта",
        categoryName = null, payeeName = "Страховая компания", unit = PeriodUnit.YEAR, step = 1,
        startDate = LocalDate(2026, 3, 25), alreadyImported = false,
    ),
)

private val cleanReport = ImportReport(
    entities = mapOf(
        EntityKind.ACCOUNT to EntityCounters(created = 12),
        EntityKind.CATEGORY to EntityCounters(created = 48),
        EntityKind.LABEL to EntityCounters(created = 15),
        EntityKind.PAYEE to EntityCounters(created = 163),
        EntityKind.OPERATION to EntityCounters(created = 14_930),
        EntityKind.ALLOCATION to EntityCounters(created = 96),
        EntityKind.RECURRING to EntityCounters(created = 4),
    ),
    referenceAllocations = 0,
    balanceMismatches = emptyList(),
    ratesResult = RatesLoadResult.Loaded,
    warnings = emptyList(),
)

private val firstAccount = AccountId(Uuid.fromLongs(1, 1))
private val secondAccount = AccountId(Uuid.fromLongs(1, 2))

private val fullReport = ImportReport(
    entities = mapOf(
        EntityKind.ACCOUNT to EntityCounters(
            created = 3, updated = 2, unchanged = 6, deletedHere = 1,
            skipped = mapOf(
                SkipReason.ZEN_DELETED to 2,
                SkipReason.ACCOUNT_DELETED_LOCALLY to 1,
                SkipReason.ACCOUNT_KEPT_LOCAL to 4,
                SkipReason.ACCOUNT_CURRENCY_LOCKED to 1,
                SkipReason.LOCAL_EDIT_NEWER to 1,
            ),
        ),
        EntityKind.CATEGORY to EntityCounters(
            created = 40, updated = 3, unchanged = 5, deletedHere = 2,
            skipped = mapOf(SkipReason.ZEN_DELETED to 6, SkipReason.CATEGORY_DELETED_LOCALLY to 2),
        ),
        EntityKind.LABEL to EntityCounters(created = 15),
        EntityKind.PAYEE to EntityCounters(created = 150, unchanged = 13),
        EntityKind.OPERATION to EntityCounters(
            created = 13_800, updated = 40, unchanged = 900,
            skipped = mapOf(
                SkipReason.ZEN_DELETED to 120,
                SkipReason.ACCOUNT_NOT_IMPORTED to 35,
                SkipReason.CATEGORY_DELETED_LOCALLY to 18,
                SkipReason.COUNTERPARTY_MISSING to 4,
                SkipReason.COUNTERPARTY_DELETED_LOCALLY to 2,
                SkipReason.UNSUPPORTED_SHAPE to 7,
                SkipReason.CURRENCY_MISMATCH to 3,
                SkipReason.UNKNOWN_INSTRUMENT to 1,
                SkipReason.INVALID_AMOUNT to 2,
                SkipReason.LOCAL_EDIT_NEWER to 11,
                SkipReason.RECORD_REJECTED to 5,
            ),
        ),
        EntityKind.ALLOCATION to EntityCounters(
            created = 90, updated = 6,
            skipped = mapOf(
                SkipReason.BUDGET_ZERO to 210,
                SkipReason.BUDGET_INCOME_NOT_MOVED to 36,
                SkipReason.BUDGET_TOTAL_ROW to 30,
                SkipReason.BUDGET_NO_CATEGORY to 14,
                SkipReason.BUDGET_BEFORE_HISTORY to 48,
                SkipReason.BUDGET_USER_VALUE_KEPT to 3,
                SkipReason.BUDGET_CURRENCY_DIFFERS to 8,
            ),
        ),
        EntityKind.RECURRING to EntityCounters(
            created = 4, unchanged = 1,
            skipped = mapOf(SkipReason.REMINDER_NOT_SELECTED to 3, SkipReason.REMINDER_ONE_TIME to 9),
        ),
    ),
    referenceAllocations = 22,
    balanceMismatches = listOf(
        BalanceMismatch(firstAccount, Money(1_204_550, amd), Money(1_204_000, amd)),
        BalanceMismatch(secondAccount, Money(-35_000, usd), Money(0, usd)),
    ),
    ratesResult = RatesLoadResult.Unavailable,
    warnings = ImportWarningKind.entries.mapIndexed { index, kind -> ImportWarning(kind, count = if (index % 3 == 0) 1 else index + 2) },
)

/** Every state of the screen, in the order the snapshot files are written. */
internal val previewStates: List<PreviewState> = listOf(
    PreviewState("token-empty", ImportUiState.TokenInput(hasSavedToken = false)),
    PreviewState("token-filled", ImportUiState.TokenInput(hasSavedToken = false), tokenText = "demo-token-0123456789abcdef"),
    PreviewState("token-saved", ImportUiState.TokenInput(hasSavedToken = true)),
    PreviewState("token-error-401", ImportUiState.TokenInput(hasSavedToken = false, error = FetchErrorUi.UNAUTHORIZED), tokenText = "demo-token-0123456789abcdef"),
    PreviewState("token-error-network", ImportUiState.TokenInput(hasSavedToken = true, error = FetchErrorUi.NETWORK)),
    PreviewState("loading", ImportUiState.Loading),
    PreviewState(
        "importing-accounts",
        ImportUiState.Importing(
            stage = ImportStage.ACCOUNTS, done = 12, total = 12,
            finished = mapOf(ImportStage.SETTINGS to 1, ImportStage.ACCOUNTS to 12),
        ),
    ),
    PreviewState(
        "importing-operations",
        ImportUiState.Importing(
            stage = ImportStage.OPERATIONS, done = 8_420, total = 14_930,
            finished = mapOf(
                ImportStage.SETTINGS to 1,
                ImportStage.ACCOUNTS to 12,
                ImportStage.CATEGORIES to 48,
                ImportStage.LABELS to 15,
                ImportStage.PAYEES to 163,
                ImportStage.RECURRING to 7,
            ),
        ),
    ),
    PreviewState("rules", ImportUiState.RuleSelection(rules, selected = setOf("r1", "r2", "r4", "r7"))),
    PreviewState("rules-none", ImportUiState.RuleSelection(rules, selected = emptySet())),
    PreviewState("summary-clean", ImportUiState.Summary(cleanReport), heightDp = 1000),
    PreviewState(
        "summary-full",
        ImportUiState.Summary(
            fullReport,
            accountNames = mapOf(firstAccount to "Основная карта", secondAccount to "Карта в долларах"),
        ),
        tokenSaveFailed = true,
        heightDp = 2600,
    ),
    PreviewState("failed-prepare", ImportUiState.Failed(ImportFailure.PREPARE_FAILED)),
    PreviewState("failed-write", ImportUiState.Failed(ImportFailure.WRITE_FAILED)),
)
