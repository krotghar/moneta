package app.moneta.feature.backup.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.AppUpdates
import app.moneta.core.model.common.ProblemReports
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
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
    tracked: TrackedCurrencies,
    rates: ExchangeRateRepository,
    clock: Clock,
    private val appUpdates: AppUpdates = AppUpdates.None,
    syncSummary: SyncSummary = SyncSummary.None,
    private val problemReports: ProblemReports = ProblemReports.None,
) : ViewModel() {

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
        accounts.observeAccounts(includeArchived = false),
        categories.observeCategories(includeArchived = false),
        tags.observeTags(includeArchived = false),
        themePreference.observe(),
    ) { (budgetSettings, lastImportAt, ratesUpdatedAt), activeAccounts, activeCategories, activeTags, themeMode ->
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

    private val _openUrl = Channel<String>(Channel.BUFFERED)

    /** Addresses for the screen to open in the browser. */
    val openUrl: Flow<String> = _openUrl.receiveAsFlow()

    private var reportJob: Job? = null

    fun onReportProblem() {
        if (reportJob?.isActive == true) return
        reportJob = viewModelScope.launch { problemReports.formUrl()?.let { _openUrl.send(it) } }
    }

    /** Saves the main currency; ignored once it is set. */
    fun setMainCurrency(currency: CurrencyCode) {
        val current = state.value as? SettingsUiState.Loaded ?: return
        if (!current.canChangeMainCurrency) return
        viewModelScope.launch { settings.setMainCurrency(currency) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { themePreference.set(mode) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
