package app.moneta.feature.backup

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.budget.BudgetSettings
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ConnectorSignIn
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.DeletedOperation
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.rates.TrackedCurrencies
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.PreparedRestore
import app.moneta.feature.backup.model.RestoreSource
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.LastExport
import app.moneta.feature.backup.settings.ColorSourcePreference
import app.moneta.feature.backup.settings.SettingsUiState
import app.moneta.feature.backup.settings.SettingsViewModel
import app.moneta.feature.backup.settings.ThemeMode
import app.moneta.feature.backup.settings.ThemePreference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.OperationRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val GBP = CurrencyCode("GBP")
private val CHF = CurrencyCode("CHF")
private val KZT = CurrencyCode("KZT")

private val meta = RecordMeta(
    createdAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
    updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
    deletedAt = null,
    authorId = AuthorId(Uuid.fromLongs(0, 1)),
)

private val noSettings = BudgetSettings(mainCurrency = null, startMonth = null)
private val usdSettings = BudgetSettings(mainCurrency = USD, startMonth = null)
private val kztSettings = BudgetSettings(mainCurrency = KZT, startMonth = null)
private val earlierUpdate = Instant.fromEpochMilliseconds(1_700_100_000_000)
private val laterUpdate = Instant.fromEpochMilliseconds(1_700_200_000_000)
private val usdRate = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(5, 1)), LocalDate(2023, 11, 14), USD, AMD, FixedDecimal(400_000_000),
    RateSource.CBA, meta.copy(updatedAt = earlierUpdate),
)
private val eurRate = usdRate.copy(
    id = ExchangeRateId(Uuid.fromLongs(5, 2)), base = EUR, meta = meta.copy(updatedAt = laterUpdate),
)
private val importedAt = Instant.fromEpochMilliseconds(1_750_000_000_000)

private val euroAccount = Account(
    AccountId(Uuid.fromLongs(1, 1)), "Euro", AccountType.CARD, EUR, true, false,
    Money(0, EUR), LocalDate(2026, 1, 1), null, null, meta,
)
private val poundAccount = euroAccount.copy(id = AccountId(Uuid.fromLongs(1, 2)), name = "Pound", currency = GBP)
private val archivedFrancAccount = euroAccount.copy(
    id = AccountId(Uuid.fromLongs(1, 3)), name = "Franc", currency = CHF, archived = true,
)

private val groceries = Category(
    CategoryId(Uuid.fromLongs(2, 1)), null, "Groceries", CategoryKind.EXPENSE, false, false, null, null, null, meta,
)
private val bakery = groceries.copy(id = CategoryId(Uuid.fromLongs(2, 2)), parentId = groceries.id, name = "Bakery")
private val oldCategory = groceries.copy(id = CategoryId(Uuid.fromLongs(2, 3)), name = "Old", archived = true)
private val uncategorized = groceries.copy(id = CategoryId.UNCATEGORIZED, name = "Uncategorized", isSystem = true)

private val tripTag = Tag(TagId(Uuid.fromLongs(3, 1)), "Trip", false, null, meta)
private val oldTag = tripTag.copy(id = TagId(Uuid.fromLongs(3, 2)), name = "Old", archived = true)

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val budgetSettings = MutableStateFlow(noSettings)
    private val accounts = MutableStateFlow<List<Account>>(emptyList())
    private val categories = MutableStateFlow<List<Category>>(emptyList())
    private val tags = MutableStateFlow<List<Tag>>(emptyList())
    private val lastImportAt = MutableStateFlow<Instant?>(null)
    private val themeMode = MutableStateFlow(ThemeMode.System)
    private val themeCalls = mutableListOf<ThemeMode>()
    private val colorSource = MutableStateFlow(ColorSource.Wallpaper)
    private val colorSourceCalls = mutableListOf<ColorSource>()
    private val tracked = MutableStateFlow<Set<CurrencyCode>>(emptySet())
    private val storedRates = MutableStateFlow<List<ExchangeRate>>(emptyList())
    private val mainCurrencyCalls = mutableListOf<CurrencyCode>()
    private val chosenAccount = MutableStateFlow<AccountId?>(null)
    private val defaultAccountPreference = object : DefaultAccountPreference {
        override fun observe(): Flow<AccountId?> = chosenAccount
        override suspend fun set(id: AccountId) {
            chosenAccount.value = id
        }
    }

    private val settingsRepository = object : SettingsRepository {
        override fun observeBudgetSettings(): Flow<BudgetSettings> = budgetSettings
        override suspend fun setMainCurrency(currency: CurrencyCode) {
            mainCurrencyCalls += currency
        }
        override suspend fun setBudgetStartMonth(month: YearMonth) = error("unexpected")
        override fun observeLastImportAt(): Flow<Instant?> = lastImportAt
        override suspend fun setLastImportAt(at: Instant) = error("unexpected")
    }
    private val accountRepository = object : AccountRepository {
        override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> =
            accounts.map { list -> list.filter { includeArchived || !it.archived } }
        override fun observeAccount(id: AccountId) = error("unexpected")
        override fun observeBalances(asOf: LocalDate?): Flow<List<AccountBalance>> = error("unexpected")
        override suspend fun create(input: AccountInput, externalRef: ExternalRef?) = error("unexpected")
        override suspend fun update(id: AccountId, input: AccountInput) = error("unexpected")
        override suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?) =
            error("unexpected")
        override suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean) = error("unexpected")

        override suspend fun updatePlanning(id: AccountId, goal: AccountGoal?, loanPlan: LoanPlan?): Unit = error("unexpected")
        override suspend fun delete(id: AccountId) = error("unexpected")
        override suspend fun findByExternalRef(ref: ExternalRef) = error("unexpected")
    }
    private val categoryRepository = object : CategoryRepository {
        override fun observeCategories(includeArchived: Boolean): Flow<List<Category>> =
            categories.map { list -> list.filter { includeArchived || !it.archived } }
        override fun observeCategory(id: CategoryId) = error("unexpected")
        override suspend fun create(input: CategoryInput, externalRef: ExternalRef?) = error("unexpected")
        override suspend fun update(id: CategoryId, input: CategoryInput, putBack: Boolean) = error("unexpected")
        override suspend fun delete(id: CategoryId) = error("unexpected")
        override suspend fun restore(id: CategoryId) = error("unexpected")
        override suspend fun findByExternalRef(ref: ExternalRef) = error("unexpected")
    }
    private val tagRepository = object : TagRepository {
        override fun observeTags(includeArchived: Boolean): Flow<List<Tag>> =
            tags.map { list -> list.filter { includeArchived || !it.archived } }
        override suspend fun create(input: TagInput, externalRef: ExternalRef?) = error("unexpected")
        override suspend fun update(id: TagId, input: TagInput) = error("unexpected")
        override suspend fun delete(id: TagId) = error("unexpected")
        override suspend fun restore(id: TagId) = error("unexpected")
        override suspend fun findByExternalRef(ref: ExternalRef) = error("unexpected")
        override suspend fun findByName(name: String) = error("unexpected")
    }
    private val themePreference = object : ThemePreference {
        override fun observe(): Flow<ThemeMode> = themeMode
        override fun cached(): ThemeMode? = themeMode.value
        override suspend fun set(mode: ThemeMode) {
            themeCalls += mode
        }
    }

    private val colorSourcePreference = object : ColorSourcePreference {
        override fun observe(): Flow<ColorSource> = colorSource
        override fun cached(): ColorSource? = colorSource.value
        override suspend fun set(source: ColorSource) {
            colorSourceCalls += source
        }
    }

    private val trackedCurrencies = object : TrackedCurrencies {
        override fun observe(): Flow<Set<CurrencyCode>> = tracked
    }
    private val exchangeRates = object : ExchangeRateRepository {
        override fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate) =
            error("unexpected")
        override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> =
            storedRates.map { list -> list.firstOrNull { it.base == base && it.quote == quote } }
        override suspend fun upsert(input: ExchangeRateInput) = error("unexpected")
        override suspend fun upsertAll(inputs: List<ExchangeRateInput>) = error("unexpected")
        override suspend fun delete(id: ExchangeRateId) = error("unexpected")
    }
    private val clock = object : Clock {
        override fun now() = Instant.fromEpochMilliseconds(1_700_000_000_000)
    }

    private val formUrl = "https://issue.example.invalid/#t=rl_test"
    private val problemReports = object : ProblemReports {
        override suspend fun isAvailable(): Boolean = true

        override suspend fun formUrl(): String = formUrl

        override suspend fun identity(): String = "Мама (Pixel)"

        override suspend fun approveSignIn(code: String) = SignInResult.Approved
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `WHEN nothing collected yet EXPECT loading state`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        val expected = SettingsUiState.Loading

        // Do
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN settings loaded EXPECT whole ui state`() = runTest {
        // Prepare
        budgetSettings.value = usdSettings
        accounts.value = listOf(euroAccount)
        categories.value = listOf(groceries, bakery, uncategorized)
        tags.value = listOf(tripTag)
        lastImportAt.value = importedAt
        themeMode.value = ThemeMode.Dark
        colorSource.value = ColorSource.Moneta
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            dynamicColorAvailable = true,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = SettingsUiState.Loaded(
            mainCurrency = USD,
            currencyOptions = listOf(AMD, EUR, CurrencyCode("RUB"), USD),
            categoryCount = 2,
            tagCount = 1,
            lastImportAt = importedAt,
            ratesUpdatedAt = null,
            themeMode = ThemeMode.Dark,
            colorSource = ColorSource.Moneta,
            dynamicColorAvailable = true,
            defaultAccount = euroAccount,
            accountOptions = listOf(euroAccount),
        )

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived tags and categories and uncategorized exist EXPECT only active ones counted`() = runTest {
        // Prepare
        categories.value = listOf(groceries, oldCategory, uncategorized)
        tags.value = listOf(tripTag, oldTag)
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 1 to 1

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).let { it.categoryCount to it.tagCount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts have other currencies EXPECT amd first then alphabetical with active accounts and main`() =
        runTest {
            // Prepare
            budgetSettings.value = kztSettings
            accounts.value = listOf(poundAccount, archivedFrancAccount)
            val viewModel = SettingsViewModel(
                settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            )
            backgroundScope.launch { viewModel.state.collect {} }
            val expected = listOf(AMD, EUR, GBP, KZT, CurrencyCode("RUB"), USD)

            // Do
            advanceUntilIdle()
            val actual = (viewModel.state.value as SettingsUiState.Loaded).currencyOptions

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN main currency not set EXPECT main currency changeable`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = true

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).canChangeMainCurrency

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency set EXPECT main currency not changeable`() = runTest {
        // Prepare
        budgetSettings.value = usdSettings
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).canChangeMainCurrency

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency selected while not set EXPECT single save call with that currency`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(EUR)

        // Do
        viewModel.setMainCurrency(EUR)
        advanceUntilIdle()
        val actual = mainCurrencyCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency selected while already set EXPECT no save call`() = runTest {
        // Prepare
        budgetSettings.value = usdSettings
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = emptyList<CurrencyCode>()

        // Do
        viewModel.setMainCurrency(EUR)
        advanceUntilIdle()
        val actual = mainCurrencyCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN theme mode selected EXPECT single preference save with that mode`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        val expected = listOf(ThemeMode.Dark)

        // Do
        viewModel.setThemeMode(ThemeMode.Dark)
        advanceUntilIdle()
        val actual = themeCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN color source chosen EXPECT it passed to preference`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        val expected = listOf(ColorSource.Moneta)

        // Do
        viewModel.setColorSource(ColorSource.Moneta)
        advanceUntilIdle()
        val actual = colorSourceCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dynamic color unavailable EXPECT loaded state says so`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            dynamicColorAvailable = false,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).dynamicColorAvailable

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dynamic color available EXPECT loaded state says so`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            dynamicColorAvailable = true,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = true

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).dynamicColorAvailable

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tracked currencies have rates EXPECT newest update time among them`() = runTest {
        // Prepare
        tracked.value = setOf(USD, EUR)
        storedRates.value = listOf(usdRate, eurRate)
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: Instant? = laterUpdate

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).ratesUpdatedAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no currency is tracked EXPECT no rates update time`() = runTest {
        // Prepare
        storedRates.value = listOf(usdRate)
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: Instant? = null

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).ratesUpdatedAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reporting a problem EXPECT the form url to open`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            problemReports = problemReports,
        )
        val opened = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.openUrl.collect { opened += it } }

        // Do
        viewModel.onReportProblem()
        advanceUntilIdle()

        // Check
        val expected = listOf(formUrl)
        assertEquals(expected, opened)
    }

    @Test
    fun `WHEN the device is in a family EXPECT the web sign-in row shows its member`() = runTest {
        // Prepare
        val webSignIn = object : WebSignIn by WebSignIn.None {
            override suspend fun memberName(): String = "Мама"
        }
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            webSignIn = webSignIn,
        )
        backgroundScope.launch { viewModel.webSignInMember.collect {} }

        // Do
        advanceUntilIdle()
        val actual = viewModel.webSignInMember.value

        // Check
        val expected = "Мама"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is not in a family EXPECT no web sign-in row`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.webSignInMember.collect {} }

        // Do
        advanceUntilIdle()
        val actual = viewModel.webSignInMember.value

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN the device is in a family EXPECT the Claude row shows its member`() = runTest {
        // Prepare
        val connectorSignIn = object : ConnectorSignIn by ConnectorSignIn.None {
            override suspend fun memberName(): String = "Мама"
        }
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            connectorSignIn = connectorSignIn,
        )
        backgroundScope.launch { viewModel.connectorSignInMember.collect {} }

        // Do
        advanceUntilIdle()
        val actual = viewModel.connectorSignInMember.value

        // Check
        val expected = "Мама"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is not in a family EXPECT no Claude row`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
        )
        backgroundScope.launch { viewModel.connectorSignInMember.collect {} }

        // Do
        advanceUntilIdle()
        val actual = viewModel.connectorSignInMember.value

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN a form exists EXPECT the report row available`() = runTest {
        // Prepare
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            problemReports = problemReports,
        )
        backgroundScope.launch { viewModel.reportAvailable.collect {} }

        // Do
        advanceUntilIdle()
        val actual = viewModel.reportAvailable.value

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN tapping report twice while the link is prepared EXPECT one form opened`() = runTest {
        // Prepare
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val slowReports = object : ProblemReports by problemReports {
            override suspend fun formUrl(): String {
                calls++
                gate.await()
                return formUrl
            }
        }
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            problemReports = slowReports,
        )
        val opened = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.openUrl.collect { opened += it } }

        // Do
        viewModel.onReportProblem()
        advanceUntilIdle()
        viewModel.onReportProblem()
        gate.complete(Unit)
        advanceUntilIdle()

        // Check
        val expected = listOf(formUrl) to 1
        assertEquals(expected, opened to calls)
    }

    @Test
    fun `WHEN there is no form EXPECT nothing opened`() = runTest {
        // Prepare
        val noForm = object : ProblemReports by problemReports {
            override suspend fun formUrl(): String? = null
        }
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            problemReports = noForm,
        )
        val opened = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.openUrl.collect { opened += it } }

        // Do
        viewModel.onReportProblem()
        advanceUntilIdle()

        // Check
        val expected = emptyList<String>()
        assertEquals(expected, opened)
    }

    @Test
    fun `WHEN no default account chosen EXPECT first budget account in order of accounts`() = runTest {
        // Prepare
        val offBudget = euroAccount.copy(id = AccountId(Uuid.fromLongs(1, 4)), name = "Cash", inBudget = false)
        accounts.value = listOf(poundAccount, offBudget, euroAccount)
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            defaultAccountPreference = defaultAccountPreference,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = euroAccount

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).defaultAccount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN default account selected EXPECT it saved and shown`() = runTest {
        // Prepare
        accounts.value = listOf(euroAccount, poundAccount)
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            defaultAccountPreference = defaultAccountPreference,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = poundAccount.id to poundAccount

        // Do
        viewModel.setDefaultAccount(poundAccount.id)
        advanceUntilIdle()
        val actual = chosenAccount.value to (viewModel.state.value as SettingsUiState.Loaded).defaultAccount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing chosen and another account is spent from more EXPECT it shown as the default`() = runTest {
        // Prepare
        accounts.value = listOf(euroAccount, poundAccount)
        val expense = Operation(
            OperationId(Uuid.fromLongs(4, 1)), LocalDate(2023, 11, 14), OperationDetails.Expense(poundAccount.id, 1_000, null, null),
            null, emptySet(), null, null, null, meta,
        )
        val operations = object : OperationRepository {
            override fun observeOperations(filter: OperationFilter): Flow<List<Operation>> = flowOf(listOf(expense))
            override fun observeOperation(id: OperationId) = error("unexpected")
            override suspend fun create(
                input: OperationInput, externalRef: ExternalRef?, originalPayee: String?, recurringOperationId: RecurringOperationId?,
            ) = error("unexpected")
            override suspend fun createAll(items: List<NewOperation>) = error("unexpected")
            override suspend fun update(id: OperationId, input: OperationInput) = error("unexpected")
            override suspend fun updateAll(items: Map<OperationId, OperationInput>) = error("unexpected")
            override suspend fun change(ids: Set<OperationId>, putBack: Boolean, change: (Operation) -> OperationInput?) = error("unexpected")
            override suspend fun delete(id: OperationId) = error("unexpected")
            override suspend fun restore(id: OperationId) = error("unexpected")
            override suspend fun deleteAll(ids: Set<OperationId>, accept: (Operation) -> Boolean) = error("unexpected")
            override suspend fun restoreAll(deleted: List<DeletedOperation>) = error("unexpected")
            override suspend fun markReconciled(ids: Set<OperationId>) = error("unexpected")
            override suspend fun setReconciled(ids: Set<OperationId>, reconciled: Boolean, accept: (Operation) -> Boolean) = error("unexpected")
            override suspend fun findByExternalRef(ref: ExternalRef) = error("unexpected")
        }
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            defaultAccountPreference = defaultAccountPreference,
            operations = operations,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = poundAccount

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).defaultAccount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen default account is archived EXPECT first budget account shown`() = runTest {
        // Prepare
        accounts.value = listOf(euroAccount, archivedFrancAccount)
        chosenAccount.value = archivedFrancAccount.id
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            defaultAccountPreference = defaultAccountPreference,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = euroAccount

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as SettingsUiState.Loaded).defaultAccount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a copy was made while away EXPECT its date after the screen shows up again`() = runTest {
        // Prepare
        var stored: Instant? = null
        val backups = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = stored
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = SettingsViewModel(
            settingsRepository, accountRepository, categoryRepository, tagRepository, themePreference, colorSourcePreference, trackedCurrencies, exchangeRates, clock,
            backups = backups,
        )
        viewModel.refreshLastExport()
        advanceUntilIdle()
        stored = importedAt
        val expected = listOf<LastExport>(LastExport.Never, LastExport.At(importedAt))

        // Do
        val before = viewModel.lastExport.value
        viewModel.refreshLastExport()
        advanceUntilIdle()
        val actual = listOf(before, viewModel.lastExport.value)

        // Check
        assertEquals(expected, actual)
    }
}
