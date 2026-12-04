package app.moneta.feature.imports

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.rate.Bank
import app.moneta.imports.zenmoney.ZenmoneyDiffSource
import app.moneta.imports.zenmoney.ZenmoneyImporter
import app.moneta.imports.zenmoney.ZenmoneyMapper
import app.moneta.imports.zenmoney.ZenmoneyTokenStore
import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.model.BalanceMismatch
import app.moneta.imports.zenmoney.model.ImportProgress
import app.moneta.imports.zenmoney.model.ImportReport
import app.moneta.imports.zenmoney.model.ImportStage
import app.moneta.imports.zenmoney.model.MappedImport
import app.moneta.imports.zenmoney.model.RecurringCandidate
import app.moneta.imports.zenmoney.model.ZenmoneyFetchError
import app.moneta.imports.zenmoney.model.ZenmoneyToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val SYNTHETIC_SECRET = "synthetic-secret-value"

private val emptyDiff = ZenmoneyDiff()

private val emptyReport = ImportReport(
    entities = emptyMap(),
    referenceAllocations = 0,
    balanceMismatches = emptyList(),
    ratesResult = null,
    warnings = emptyList(),
)

private val ruleOne = RecurringCandidate(
    zenId = "rule-1",
    kind = OperationKind.EXPENSE,
    amount = Money(1_000, CurrencyCode("RUB")),
    accountName = "Account A",
    categoryName = null,
    payeeName = null,
    unit = PeriodUnit.MONTH,
    step = 1,
    startDate = LocalDate(2024, 1, 1),
    alreadyImported = false,
)

private val ruleTwo = ruleOne.copy(zenId = "rule-2")

private val rub = CurrencyCode("RUB")
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val missingAccountId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val recordMeta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val cardAccount = Account(
    cardId, "Card A", AccountType.CARD, rub, true, false, Money(0, rub), LocalDate(2024, 1, 1), null, null, recordMeta,
)
private val mismatch = BalanceMismatch(cardId, Money(100, rub), Money(90, rub))
private val reportWithMismatch = emptyReport.copy(balanceMismatches = listOf(mismatch))
private val reportWithMissingAccount = emptyReport.copy(
    balanceMismatches = listOf(BalanceMismatch(missingAccountId, Money(100, rub), Money(90, rub))),
)

private class FakeAccountRepository : AccountRepository {
    var accounts: List<Account> = emptyList()
    var readFails = false

    override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> = flow {
        if (readFails) throw IllegalStateException("accounts unreadable")
        emit(accounts)
    }

    override fun observeAccount(id: AccountId): Flow<Account?> = error("not used")
    override fun observeBalances(asOf: LocalDate?): Flow<List<AccountBalance>> = error("not used")
    override suspend fun create(input: AccountInput, externalRef: ExternalRef?): AccountId = error("not used")
    override suspend fun update(id: AccountId, input: AccountInput): Unit = error("not used")
    override suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?): Unit =
        error("not used")
    override suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean): Unit = error("not used")

    override suspend fun updatePlanning(id: AccountId, goal: AccountGoal?, loanPlan: LoanPlan?): Unit = error("not used")
    override suspend fun delete(id: AccountId): Unit = error("not used")
    override suspend fun findByExternalRef(ref: ExternalRef): Account? = error("not used")
}

private class FakeDiffSource : ZenmoneyDiffSource {
    var error: ZenmoneyFetchError? = null
    var receivedToken: ZenmoneyToken? = null
    var fetchCount = 0

    override suspend fun fetchFullDiff(token: ZenmoneyToken): ZenmoneyDiff {
        receivedToken = token
        fetchCount++
        error?.let { throw it }
        return emptyDiff
    }
}

private class FakeTokenStore(var stored: ZenmoneyToken? = null) : ZenmoneyTokenStore {
    var readFails = false
    var saveFails = false
    var clearFails = false
    var readDelayMillis = 0L

    override suspend fun read(): ZenmoneyToken? {
        delay(readDelayMillis)
        if (readFails) throw IllegalStateException("store unreadable")
        return stored
    }

    override suspend fun save(token: ZenmoneyToken) {
        if (saveFails) throw IllegalStateException("store unwritable")
        stored = token
    }

    override suspend fun clear() {
        if (clearFails) throw IllegalStateException("store unwritable")
        stored = null
    }
}

private class FakeMapper(var candidates: List<RecurringCandidate> = emptyList()) : ZenmoneyMapper {
    var failuresLeft = 0

    override fun recurringCandidates(diff: ZenmoneyDiff): List<RecurringCandidate> {
        if (failuresLeft > 0) {
            failuresLeft--
            throw IllegalStateException("mapping failed")
        }
        return candidates
    }
    override fun map(diff: ZenmoneyDiff, selectedReminderIds: Set<String>, today: LocalDate): MappedImport =
        error("not used by view model")
}

private class FakeImporter : ZenmoneyImporter {
    var importedIds: Set<String> = emptySet()
    var failuresLeft = 0
    var progressToEmit: List<ImportProgress> = emptyList()
    var receivedSelected: Set<String>? = null
    var report: ImportReport = emptyReport

    override suspend fun import(
        diff: ZenmoneyDiff,
        selectedReminderIds: Set<String>,
        onProgress: (ImportProgress) -> Unit,
    ): ImportReport {
        receivedSelected = selectedReminderIds
        progressToEmit.forEach(onProgress)
        if (failuresLeft > 0) {
            failuresLeft--
            throw IllegalStateException("write failed")
        }
        return report
    }

    override suspend fun importedReminderIds(): Set<String> = importedIds
}

@OptIn(ExperimentalCoroutinesApi::class)
class ImportViewModelTest {

    private val diffSource = FakeDiffSource()
    private val tokenStore = FakeTokenStore()
    private val mapper = FakeMapper()
    private val importer = FakeImporter()
    private val accountRepository = FakeAccountRepository()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = ImportViewModel(diffSource, tokenStore, mapper, importer, accountRepository, Dispatchers.Main)

    @Test
    fun `WHEN token entered and rules exist EXPECT rule selection with nothing selected`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne, ruleTwo)
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.RuleSelection(candidates = listOf(ruleOne, ruleTwo), selected = emptySet())
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token entered and no rules EXPECT loading then importing then summary`() = runTest {
        // Prepare
        val viewModel = createViewModel()
        val states = mutableListOf<ImportUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.toList(states) }
        advanceUntilIdle()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = listOf(
            ImportUiState.TokenInput(hasSavedToken = false),
            ImportUiState.Loading,
            ImportUiState.Importing(ImportStage.SETTINGS, done = 0, total = 0),
            ImportUiState.Summary(emptyReport),
        )
        val actual = states.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token entered EXPECT it is passed to the diff source`() = runTest {
        // Prepare
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ZenmoneyToken(SYNTHETIC_SECRET)
        val actual = diffSource.receivedToken
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token entered with remember EXPECT it is saved`() = runTest {
        // Prepare
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = true)
        advanceUntilIdle()

        // Check
        val expected = ZenmoneyToken(SYNTHETIC_SECRET)
        val actual = tokenStore.stored
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token entered without remember EXPECT nothing saved`() = runTest {
        // Prepare
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        assertNull(tokenStore.stored)
    }

    @Test
    fun `WHEN server rejects token EXPECT token input with unauthorized error`() = runTest {
        // Prepare
        diffSource.error = ZenmoneyFetchError.Unauthorized()
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false, error = FetchErrorUi.UNAUTHORIZED)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN view model created with saved token EXPECT token input marked as having saved token`() = runTest {
        // Prepare
        tokenStore.stored = ZenmoneyToken(SYNTHETIC_SECRET)

        // Do
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = true)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved token used EXPECT it is passed to the diff source`() = runTest {
        // Prepare
        tokenStore.stored = ZenmoneyToken(SYNTHETIC_SECRET)
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Do
        viewModel.onUseSavedToken()
        advanceUntilIdle()

        // Check
        val expected = ZenmoneyToken(SYNTHETIC_SECRET)
        val actual = diffSource.receivedToken
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token forgotten EXPECT store cleared`() = runTest {
        // Prepare
        tokenStore.stored = ZenmoneyToken(SYNTHETIC_SECRET)
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Do
        viewModel.onForgetToken()
        advanceUntilIdle()

        // Check
        assertNull(tokenStore.stored)
    }

    @Test
    fun `WHEN token forgotten EXPECT loading never shown`() = runTest {
        // Prepare
        tokenStore.stored = ZenmoneyToken(SYNTHETIC_SECRET)
        val viewModel = createViewModel()
        advanceUntilIdle()
        val states = mutableListOf<ImportUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.toList(states) }

        // Do
        viewModel.onForgetToken()
        advanceUntilIdle()

        // Check
        val expected = listOf(
            ImportUiState.TokenInput(hasSavedToken = true),
            ImportUiState.TokenInput(hasSavedToken = false),
        )
        val actual = states.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token forgotten EXPECT token input without saved token`() = runTest {
        // Prepare
        tokenStore.stored = ZenmoneyToken(SYNTHETIC_SECRET)
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Do
        viewModel.onForgetToken()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previously imported rule exists EXPECT it is marked and selected by default`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne, ruleTwo)
        importer.importedIds = setOf("rule-1")
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.RuleSelection(
            candidates = listOf(ruleOne.copy(alreadyImported = true), ruleTwo),
            selected = setOf("rule-1"),
        )
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule toggled and import started EXPECT chosen rules passed to importer`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne, ruleTwo)
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onToggleRule("rule-2")
        viewModel.onStartImport()
        advanceUntilIdle()

        // Check
        val expected = setOf("rule-2")
        val actual = importer.receivedSelected
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule toggled twice EXPECT it is not selected`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne)
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onToggleRule("rule-1")
        viewModel.onToggleRule("rule-1")

        // Check
        val expected = ImportUiState.RuleSelection(candidates = listOf(ruleOne), selected = emptySet())
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN importer reports progress EXPECT importing states with that progress`() = runTest {
        // Prepare
        importer.progressToEmit = listOf(
            ImportProgress(ImportStage.OPERATIONS, done = 500, total = 1_000),
            ImportProgress(ImportStage.OPERATIONS, done = 1_000, total = 1_000),
        )
        val viewModel = createViewModel()
        val states = mutableListOf<ImportUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.toList(states) }
        advanceUntilIdle()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = listOf(
            ImportUiState.Importing(ImportStage.OPERATIONS, done = 500, total = 1_000),
            ImportUiState.Importing(
                ImportStage.OPERATIONS, done = 1_000, total = 1_000,
                finished = mapOf(ImportStage.OPERATIONS to 1_000),
            ),
        )
        val actual = states.filter { it is ImportUiState.Importing && it.stage == ImportStage.OPERATIONS }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import finishes EXPECT summary with the report`() = runTest {
        // Prepare
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.Summary(emptyReport)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN write fails EXPECT failed state`() = runTest {
        // Prepare
        importer.failuresLeft = 1
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.Failed(ImportFailure.WRITE_FAILED)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import retried after failure EXPECT summary`() = runTest {
        // Prepare
        importer.failuresLeft = 1
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onRetry()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.Summary(emptyReport)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import done EXPECT token input`() = runTest {
        // Prepare
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onDone()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole flow passed EXPECT no state text contains the token`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne)
        diffSource.error = ZenmoneyFetchError.Unauthorized()
        val viewModel = createViewModel()
        val states = mutableListOf<ImportUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.toList(states) }
        advanceUntilIdle()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = true)
        advanceUntilIdle()
        diffSource.error = null
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = true)
        advanceUntilIdle()
        viewModel.onStartImport()
        advanceUntilIdle()

        // Check
        val actual = states.joinToString("\n") { it.toString() }.contains(SYNTHETIC_SECRET)
        assertFalse(actual)
    }

    @Test
    fun `WHEN saved token cannot be read EXPECT token input without saved token`() = runTest {
        // Prepare
        tokenStore.readFails = true

        // Do
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token cannot be saved EXPECT import goes on to rule selection`() = runTest {
        // Prepare
        tokenStore.saveFails = true
        mapper.candidates = listOf(ruleOne)
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = true)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.RuleSelection(candidates = listOf(ruleOne), selected = emptySet())
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token cannot be saved EXPECT save failure flag raised`() = runTest {
        // Prepare
        tokenStore.saveFails = true
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = true)
        advanceUntilIdle()

        // Check
        assertTrue(viewModel.tokenSaveFailed.value)
    }

    @Test
    fun `WHEN token rejected by server EXPECT token not saved`() = runTest {
        // Prepare
        diffSource.error = ZenmoneyFetchError.Unauthorized()
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = true)
        advanceUntilIdle()

        // Check
        assertNull(tokenStore.stored)
    }

    @Test
    fun `WHEN token entered twice before load finishes EXPECT diff fetched once`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne)
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = 1
        val actual = diffSource.fetchCount
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import started after rule selection EXPECT diff reloaded`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne)
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onStartImport()
        advanceUntilIdle()

        // Check
        val expected = 2
        val actual = diffSource.fetchCount
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import retried after write failure EXPECT diff reloaded`() = runTest {
        // Prepare
        importer.failuresLeft = 1
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onRetry()
        advanceUntilIdle()

        // Check
        val expected = 2
        val actual = diffSource.fetchCount
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reload on retry fails with network error EXPECT token input with that error`() = runTest {
        // Prepare
        importer.failuresLeft = 1
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()
        diffSource.error = ZenmoneyFetchError.Network()

        // Do
        viewModel.onRetry()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false, error = FetchErrorUi.NETWORK)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule preparation fails and retried EXPECT rule selection`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne)
        mapper.failuresLeft = 1
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onRetry()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.RuleSelection(candidates = listOf(ruleOne), selected = emptySet())
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule preparation fails EXPECT prepare failed state`() = runTest {
        // Prepare
        mapper.failuresLeft = 1
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.Failed(ImportFailure.PREPARE_FAILED)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN slow saved token check finishes after rejected token EXPECT error kept`() = runTest {
        // Prepare
        tokenStore.readDelayMillis = 1_000
        diffSource.error = ZenmoneyFetchError.Unauthorized()
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false, error = FetchErrorUi.UNAUTHORIZED)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN slow saved token check finishes during loading EXPECT loading not overwritten`() = runTest {
        // Prepare
        tokenStore.readDelayMillis = 1_000
        mapper.candidates = listOf(ruleOne)
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.RuleSelection(candidates = listOf(ruleOne), selected = emptySet())
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN forgetting token fails EXPECT token input without saved token`() = runTest {
        // Prepare
        tokenStore.stored = ZenmoneyToken(SYNTHETIC_SECRET)
        tokenStore.clearFails = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Do
        viewModel.onForgetToken()
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token forgotten and saved token used right after EXPECT saved token not used`() = runTest {
        // Prepare
        tokenStore.stored = ZenmoneyToken(SYNTHETIC_SECRET)
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Do
        viewModel.onForgetToken()
        viewModel.onUseSavedToken()
        advanceUntilIdle()

        // Check
        val expected = 0
        val actual = diffSource.fetchCount
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN diff reloaded on retry EXPECT importing state and no loading`() = runTest {
        // Prepare
        importer.failuresLeft = 1
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()
        val states = mutableListOf<ImportUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.toList(states) }

        // Do
        viewModel.onRetry()
        advanceUntilIdle()

        // Check
        val expected = listOf(
            ImportUiState.Failed(ImportFailure.WRITE_FAILED),
                        ImportUiState.Importing(ImportStage.SETTINGS, done = 0, total = 0),
            ImportUiState.Summary(emptyReport),
        )
        val actual = states.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all rules selected EXPECT every candidate selected`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne, ruleTwo)
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Do
        viewModel.onSetAllRules(true)

        // Check
        val expected = ImportUiState.RuleSelection(
            candidates = listOf(ruleOne, ruleTwo),
            selected = setOf("rule-1", "rule-2"),
        )
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all rules cleared EXPECT nothing selected`() = runTest {
        // Prepare
        mapper.candidates = listOf(ruleOne, ruleTwo)
        val viewModel = createViewModel()
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()
        viewModel.onSetAllRules(true)

        // Do
        viewModel.onSetAllRules(false)

        // Check
        val expected = ImportUiState.RuleSelection(candidates = listOf(ruleOne, ruleTwo), selected = emptySet())
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all rules selected outside rule selection EXPECT state unchanged`() = runTest {
        // Prepare
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Do
        viewModel.onSetAllRules(true)

        // Check
        val expected = ImportUiState.TokenInput(hasSavedToken = false)
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stages are reported EXPECT finished stages accumulated in order of events`() = runTest {
        // Prepare
        importer.progressToEmit = listOf(
            ImportProgress(ImportStage.SETTINGS, done = 1, total = 1),
            ImportProgress(ImportStage.ACCOUNTS, done = 3, total = 3),
            ImportProgress(ImportStage.OPERATIONS, done = 10, total = 40),
            ImportProgress(ImportStage.OPERATIONS, done = 40, total = 40),
        )
        val viewModel = createViewModel()
        val states = mutableListOf<ImportUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.toList(states) }
        advanceUntilIdle()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = listOf(
            ImportUiState.Importing(ImportStage.SETTINGS, 1, 1, mapOf(ImportStage.SETTINGS to 1)),
            ImportUiState.Importing(
                ImportStage.ACCOUNTS, 3, 3,
                mapOf(ImportStage.SETTINGS to 1, ImportStage.ACCOUNTS to 3),
            ),
            ImportUiState.Importing(
                ImportStage.OPERATIONS, 10, 40,
                mapOf(ImportStage.SETTINGS to 1, ImportStage.ACCOUNTS to 3),
            ),
            ImportUiState.Importing(
                ImportStage.OPERATIONS, 40, 40,
                mapOf(ImportStage.SETTINGS to 1, ImportStage.ACCOUNTS to 3, ImportStage.OPERATIONS to 40),
            ),
        )
        val actual = states.filterIsInstance<ImportUiState.Importing>().filter { it.total > 0 }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balances mismatch EXPECT summary with account names`() = runTest {
        // Prepare
        importer.report = reportWithMismatch
        accountRepository.accounts = listOf(cardAccount)
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.Summary(reportWithMismatch, mapOf(cardId to "Card A"))
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN mismatched account is not found EXPECT summary with the names that exist`() = runTest {
        // Prepare
        importer.report = reportWithMissingAccount
        accountRepository.accounts = listOf(cardAccount)
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.Summary(reportWithMissingAccount, mapOf(cardId to "Card A"))
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reading accounts fails EXPECT summary without names`() = runTest {
        // Prepare
        importer.report = reportWithMismatch
        accountRepository.readFails = true
        val viewModel = createViewModel()

        // Do
        viewModel.onTokenEntered(SYNTHETIC_SECRET, remember = false)
        advanceUntilIdle()

        // Check
        val expected = ImportUiState.Summary(reportWithMismatch, emptyMap())
        val actual = viewModel.state.value
        assertEquals(expected, actual)
    }
}
