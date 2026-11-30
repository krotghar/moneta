package app.moneytracker.feature.imports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.imports.zenmoney.ZenmoneyDiffSource
import app.moneytracker.imports.zenmoney.ZenmoneyImporter
import app.moneytracker.imports.zenmoney.ZenmoneyMapper
import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.ImportStage
import app.moneytracker.imports.zenmoney.model.RecurringCandidate
import app.moneytracker.imports.zenmoney.model.ZenmoneyFetchError
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ImportViewModel(
    private val diffSource: ZenmoneyDiffSource,
    private val tokenStore: ZenmoneyTokenStore,
    private val mapper: ZenmoneyMapper,
    private val importer: ZenmoneyImporter,
    private val accountRepository: AccountRepository,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val mutableState = MutableStateFlow<ImportUiState>(ImportUiState.TokenInput(hasSavedToken = false))
    val state: StateFlow<ImportUiState> = mutableState.asStateFlow()

    private val mutableTokenSaveFailed = MutableStateFlow(false)

    /** True when the entered token could not be stored on the device; the import itself goes on. */
    val tokenSaveFailed: StateFlow<Boolean> = mutableTokenSaveFailed.asStateFlow()

    // Kept only in memory for the current attempt so that a retry can reload the diff.
    private var token: ZenmoneyToken? = null
    private var selectedRuleIds: Set<String> = emptySet()

    init {
        viewModelScope.launch {
            val hasSavedToken = readSavedToken() != null
            mutableState.update { current ->
                if (current is ImportUiState.TokenInput && current.error == null) {
                    ImportUiState.TokenInput(hasSavedToken)
                } else {
                    current
                }
            }
        }
    }

    fun onTokenEntered(text: String, remember: Boolean) {
        val entered = text.trim()
        if (entered.isEmpty()) return
        if (mutableState.value !is ImportUiState.TokenInput) return
        mutableState.value = ImportUiState.Loading
        viewModelScope.launch {
            val entry = ZenmoneyToken(entered)
            if (fetchAndPrepare(entry) && remember) {
                try {
                    tokenStore.save(entry)
                    mutableTokenSaveFailed.value = false
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    mutableTokenSaveFailed.value = true
                }
            }
        }
    }

    fun onUseSavedToken() {
        if (mutableState.value !is ImportUiState.TokenInput) return
        mutableState.value = ImportUiState.Loading
        viewModelScope.launch {
            val saved = readSavedToken()
            if (saved == null) {
                mutableState.value = ImportUiState.TokenInput(hasSavedToken = false)
            } else {
                fetchAndPrepare(saved)
            }
        }
    }

    fun onForgetToken() {
        if (mutableState.value !is ImportUiState.TokenInput) return
        viewModelScope.launch {
            try {
                tokenStore.clear()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // The store is unusable anyway; the screen shows that no token is saved.
            }
            // Not Loading: the screen must not flash a progress while the file is removed. If the user has
            // already started something else, the state is left alone.
            mutableState.update { current ->
                if (current is ImportUiState.TokenInput) ImportUiState.TokenInput(hasSavedToken = false) else current
            }
        }
    }

    fun onToggleRule(id: String) {
        val current = mutableState.value as? ImportUiState.RuleSelection ?: return
        val selected = if (id in current.selected) current.selected - id else current.selected + id
        mutableState.value = current.copy(selected = selected)
    }

    fun onSetAllRules(selected: Boolean) {
        val current = mutableState.value as? ImportUiState.RuleSelection ?: return
        mutableState.value = current.copy(
            selected = if (selected) current.candidates.map { it.zenId }.toSet() else emptySet(),
        )
    }

    fun onStartImport() {
        val current = mutableState.value as? ImportUiState.RuleSelection ?: return
        selectedRuleIds = current.selected
        runImport()
    }

    fun onRetry() {
        val failed = mutableState.value as? ImportUiState.Failed ?: return
        when (failed.reason) {
            ImportFailure.PREPARE_FAILED -> {
                val entry = token ?: return
                mutableState.value = ImportUiState.Loading
                viewModelScope.launch { fetchAndPrepare(entry) }
            }
            ImportFailure.WRITE_FAILED -> runImport()
        }
    }

    fun onDone() {
        token = null
        selectedRuleIds = emptySet()
        mutableTokenSaveFailed.value = false
        viewModelScope.launch {
            mutableState.value = ImportUiState.TokenInput(hasSavedToken = readSavedToken() != null)
        }
    }

    private suspend fun readSavedToken(): ZenmoneyToken? = try {
        tokenStore.read()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        null
    }

    /** Loads the diff and moves to rule selection (or straight to the import). Returns true on success. */
    private suspend fun fetchAndPrepare(entry: ZenmoneyToken): Boolean {
        val fetched = fetch(entry) ?: return false
        token = entry
        prepare(fetched)
        return true
    }

    private suspend fun fetch(entry: ZenmoneyToken): ZenmoneyDiff? = try {
        diffSource.fetchFullDiff(entry)
    } catch (error: ZenmoneyFetchError) {
        token = null
        mutableState.value = ImportUiState.TokenInput(
            hasSavedToken = readSavedToken() != null,
            error = error.toUi(),
        )
        null
    }

    private suspend fun prepare(fetched: ZenmoneyDiff) {
        try {
            val importedIds = importer.importedReminderIds()
            val candidates: List<RecurringCandidate> = withContext(computationDispatcher) {
                mapper.recurringCandidates(fetched)
            }.map { it.copy(alreadyImported = it.zenId in importedIds) }
            if (candidates.isEmpty()) {
                selectedRuleIds = emptySet()
                runImport(preloaded = fetched)
            } else {
                mutableState.value = ImportUiState.RuleSelection(
                    candidates = candidates,
                    selected = candidates.filter { it.alreadyImported }.map { it.zenId }.toSet(),
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            mutableState.value = ImportUiState.Failed(ImportFailure.PREPARE_FAILED)
        }
    }

    private fun runImport(preloaded: ZenmoneyDiff? = null) {
        val entry = token ?: return
        val selected = selectedRuleIds
        val importing = ImportUiState.Importing(ImportStage.SETTINGS, done = 0, total = 0)
        // Importing from the start (also on a retry, which reloads the diff): Loading would show the note
        // about the rules that are already chosen.
        mutableState.value = importing
        viewModelScope.launch {
            val fetched = preloaded ?: fetch(entry) ?: return@launch
            try {
                var finished = emptyMap<ImportStage, Int>()
                val report = importer.import(fetched, selected) { progress ->
                    if (progress.done == progress.total) finished = finished + (progress.stage to progress.total)
                    mutableState.value = ImportUiState.Importing(
                        progress.stage,
                        progress.done,
                        progress.total,
                        finished,
                    )
                }
                val accountNames = if (report.balanceMismatches.isEmpty()) emptyMap() else readAccountNames()
                mutableState.value = ImportUiState.Summary(report, accountNames)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.value = ImportUiState.Failed(ImportFailure.WRITE_FAILED)
            }
        }
    }

    private suspend fun readAccountNames(): Map<AccountId, String> = try {
        accountRepository.observeAccounts().first().associate { it.id to it.name }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        emptyMap()
    }

    private fun ZenmoneyFetchError.toUi(): FetchErrorUi = when (this) {
        is ZenmoneyFetchError.Unauthorized -> FetchErrorUi.UNAUTHORIZED
        is ZenmoneyFetchError.Network -> FetchErrorUi.NETWORK
        is ZenmoneyFetchError.Server -> FetchErrorUi.SERVER
        is ZenmoneyFetchError.InvalidResponse -> FetchErrorUi.INVALID_RESPONSE
    }
}
