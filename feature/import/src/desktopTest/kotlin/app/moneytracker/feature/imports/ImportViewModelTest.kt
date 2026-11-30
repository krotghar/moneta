package app.moneytracker.feature.imports

import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.imports.zenmoney.ZenmoneyDiffSource
import app.moneytracker.imports.zenmoney.ZenmoneyImporter
import app.moneytracker.imports.zenmoney.ZenmoneyMapper
import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.ImportProgress
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.ImportStage
import app.moneytracker.imports.zenmoney.model.MappedImport
import app.moneytracker.imports.zenmoney.model.RecurringCandidate
import app.moneytracker.imports.zenmoney.model.ZenmoneyFetchError
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
        return emptyReport
    }

    override suspend fun importedReminderIds(): Set<String> = importedIds
}

@OptIn(ExperimentalCoroutinesApi::class)
class ImportViewModelTest {

    private val diffSource = FakeDiffSource()
    private val tokenStore = FakeTokenStore()
    private val mapper = FakeMapper()
    private val importer = FakeImporter()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = ImportViewModel(diffSource, tokenStore, mapper, importer, Dispatchers.Main)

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
            ImportUiState.Importing(ImportStage.OPERATIONS, done = 1_000, total = 1_000),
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
    fun `WHEN token forgotten EXPECT loading shown immediately and saved token not used`() = runTest {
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
    fun `WHEN diff reloaded on retry EXPECT loading state while it loads`() = runTest {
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
            ImportUiState.Loading,
            ImportUiState.Importing(ImportStage.SETTINGS, done = 0, total = 0),
            ImportUiState.Summary(emptyReport),
        )
        val actual = states.toList()
        assertEquals(expected, actual)
    }
}
