package app.moneta.feature.backup.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.theme.dynamicColorAvailable
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.DefaultAccount
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.AppUpdates
import app.moneta.core.model.common.ConnectorSignIn
import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.ReminderStore
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.common.WebSignInCheck
import app.moneta.core.model.common.SyncSummary
import app.moneta.core.model.common.SyncSummaryLine
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.feature.backup.BackupOperations
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.TrackedCurrencies
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Instant

private val AMD = CurrencyCode("AMD")
private val ALWAYS_OFFERED = listOf("AMD", "USD", "EUR", "RUB").map(::CurrencyCode)

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val settings: SettingsRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    tags: TagRepository,
    private val themePreference: ThemePreference,
    private val colorSourcePreference: ColorSourcePreference,
    tracked: TrackedCurrencies,
    rates: ExchangeRateRepository,
    clock: Clock,
    private val appUpdates: AppUpdates = AppUpdates.None,
    syncSummary: SyncSummary = SyncSummary.None,
    private val problemReports: ProblemReports = ProblemReports.None,
    private val dynamicColorAvailable: Boolean = dynamicColorAvailable(),
    private val defaultAccountPreference: DefaultAccountPreference = DefaultAccountPreference.None,
    private val reminders: ReminderStore? = null,
    planner: RecurringPlanner? = null,
    payees: PayeeRepository? = null,
    private val backups: BackupOperations? = null,
    private val webSignIn: WebSignIn = WebSignIn.None,
    private val connectorSignIn: ConnectorSignIn = ConnectorSignIn.None,
    operations: OperationRepository? = null,
) : ViewModel() {

    private val lastExportState = MutableStateFlow<LastExport>(LastExport.Loading)

    /** Date of the last copy under «Резервная копия»; read again by [refreshLastExport]. */
    val lastExport: StateFlow<LastExport> = lastExportState

    /** Rereads the date when «Ещё» shows up again: a copy may have been made on the backup screen meanwhile. */
    fun refreshLastExport() {
        val operations = backups ?: return
        viewModelScope.launch { lastExportState.value = operations.lastExportAt()?.let(LastExport::At) ?: LastExport.Never }
    }

    /** Subtitle of «Регулярные платежи»; `null` — not computed yet (or no planner here). */
    val recurringLine: StateFlow<String?> = (
        if (planner == null) {
            flowOf(null)
        } else {
            combine(
                planner.observe { it },
                accounts.observeAccounts(includeArchived = true),
                categories.observeCategories(includeArchived = true),
                payees?.observePayees() ?: flowOf(emptyList()),
            ) { view, accountList, categoryList, payeeList ->
                val names = MoreNames(
                    categories = categoryList.associateBy { it.id },
                    payees = payeeList.associate { it.id to it.name },
                    accounts = accountList.associate { it.id to it.name },
                )
                MoreLines.recurring(view.rules, view.handled, view.today, names)
            }
        }
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Subtitle of «Получатели»; `null` until read. */
    val payeesLine: StateFlow<String?> = (payees?.observePayees()?.map { MoreLines.payees(it.size) } ?: flowOf(null))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The switch of the daily reminder about operations waiting for «Провести»; `null` — no notifications here (desktop). */
    val reminderEnabled: StateFlow<Boolean?> = (reminders?.observeEnabled() ?: flowOf(null))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun setReminderEnabled(enabled: Boolean) {
        val store = reminders ?: return
        viewModelScope.launch { store.setEnabled(enabled) }
    }

    private val ratesUpdatedAt: Flow<Instant?> = tracked.observe().flatMapLatest { currencies ->
        if (currencies.isEmpty()) {
            flowOf(null)
        } else {
            val today = RatesCalendar.today(clock)
            combine(currencies.map { rates.observeRateOnOrBefore(it, RatesCalendar.AMD, today) }) { found ->
                found.filterNotNull().maxOfOrNull { it.meta.updatedAt }
            }
        }
    }

    val state: StateFlow<SettingsUiState> = combine(
        combine(settings.observeBudgetSettings(), settings.observeLastImportAt(), ratesUpdatedAt, ::Triple),
        combine(
            accounts.observeAccounts(includeArchived = false),
            defaultAccountPreference.observe(),
            operations?.observeOperations() ?: flowOf(emptyList()),
        ) { active, chosen, operationList -> active to DefaultAccount.of(active, chosen, operationList, RatesCalendar.today(clock)) },
        categories.observeCategories(includeArchived = false),
        tags.observeTags(includeArchived = false),
        combine(themePreference.observe(), colorSourcePreference.observe(), ::Pair),
    ) { (budgetSettings, lastImportAt, ratesUpdatedAt), (activeAccounts, defaultAccount), activeCategories, activeTags, (themeMode, colorSource) ->
        val main = budgetSettings.mainCurrency
        val options = (ALWAYS_OFFERED + activeAccounts.map { it.currency } + listOfNotNull(main))
            .toSet()
            .sortedWith(compareBy({ it != AMD }, { it.value }))
        SettingsUiState.Loaded(
            mainCurrency = main,
            currencyOptions = options,
            categoryCount = activeCategories.count { it.id != CategoryId.UNCATEGORIZED },
            tagCount = activeTags.size,
            lastImportAt = lastImportAt,
            ratesUpdatedAt = ratesUpdatedAt,
            themeMode = themeMode,
            colorSource = colorSource,
            dynamicColorAvailable = dynamicColorAvailable,
            defaultAccount = defaultAccount,
            accountOptions = activeAccounts.sortedByDescending { it.inBudget },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState.Loading)

    /** The app-update row; `null` when there is no in-app updating (the section is hidden). */
    val updateRow: StateFlow<AppUpdateRow?> =
        appUpdates.observeRow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The sync line of the «Синхронизация» row; `null` — not connected. */
    val syncLine: StateFlow<SyncSummaryLine?> =
        syncSummary.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun onUpdateRowClick() = appUpdates.onRowClick()

    /** Whether «Сообщить о проблеме» is shown: there is a form next to the server. */
    val reportAvailable: StateFlow<Boolean> =
        flow { emit(problemReports.isAvailable()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    // No replay: an address found after the user left the screen is dropped, not opened on return.
    private val _openUrl = MutableSharedFlow<String>()

    /** Addresses for the screen to open in the browser. */
    val openUrl: Flow<String> = _openUrl.asSharedFlow()

    private val _reportBusy = MutableStateFlow(false)

    /** The form address is being prepared (the device asks the server for a signed link). */
    val reportBusy: StateFlow<Boolean> = _reportBusy.asStateFlow()

    fun onReportProblem() {
        if (_reportBusy.value) return
        _reportBusy.value = true
        viewModelScope.launch {
            try {
                problemReports.formUrl()?.let { _openUrl.emit(it) }
            } finally {
                _reportBusy.value = false
            }
        }
    }

    /** «Member (device)» for «Войти на сайт»; `null` — the row is hidden (not in a family). */
    val signInIdentity: StateFlow<String?> =
        flow { emit(problemReports.identity()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    suspend fun approveSignIn(code: String): SignInResult = problemReports.approveSignIn(code)

    /** The member whose data a browser gets by «Войти в веб-версию»; `null` — the row is hidden (not in a family). */
    val webSignInMember: StateFlow<String?> =
        flow { emit(webSignIn.memberName()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    suspend fun inspectWebSignIn(code: String): WebSignInCheck = webSignIn.inspect(code)

    suspend fun approveWebSignIn(code: String): SignInResult = webSignIn.approve(code)

    /** The member whose data the assistant gets by «Подключить Claude или Gemini»; `null` — the row is hidden (not in a family). */
    val connectorSignInMember: StateFlow<String?> =
        flow { emit(connectorSignIn.memberName()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    suspend fun inspectConnectorSignIn(code: String): ConnectorSignInCheck = connectorSignIn.inspect(code)

    suspend fun approveConnectorSignIn(code: String): SignInResult = connectorSignIn.approve(code)

    /** Saves the main currency; ignored once it is set. */
    fun setMainCurrency(currency: CurrencyCode) {
        val current = state.value as? SettingsUiState.Loaded ?: return
        if (!current.canChangeMainCurrency) return
        viewModelScope.launch { settings.setMainCurrency(currency) }
    }

    fun setDefaultAccount(id: AccountId) {
        viewModelScope.launch { defaultAccountPreference.set(id) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { themePreference.set(mode) }
    }

    fun setColorSource(source: ColorSource) {
        viewModelScope.launch { colorSourcePreference.set(source) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
