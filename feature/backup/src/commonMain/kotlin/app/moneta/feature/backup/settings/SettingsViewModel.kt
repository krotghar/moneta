package app.moneta.feature.backup.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.theme.dynamicColorAvailable
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.DefaultAccount
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.AppUpdates
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.ReminderStore
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.SyncSummary
import app.moneta.core.model.common.SyncSummaryLine
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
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
) : ViewModel() {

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
        combine(accounts.observeAccounts(includeArchived = false), defaultAccountPreference.observe(), ::Pair),
        categories.observeCategories(includeArchived = false),
        tags.observeTags(includeArchived = false),
        combine(themePreference.observe(), colorSourcePreference.observe(), ::Pair),
    ) { (budgetSettings, lastImportAt, ratesUpdatedAt), (activeAccounts, chosenAccount), activeCategories, activeTags, (themeMode, colorSource) ->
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
            defaultAccount = DefaultAccount.of(activeAccounts, chosenAccount),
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
