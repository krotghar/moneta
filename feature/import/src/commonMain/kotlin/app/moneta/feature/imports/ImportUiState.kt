package app.moneta.feature.imports

import app.moneta.core.model.account.AccountId
import app.moneta.imports.zenmoney.model.ImportReport
import app.moneta.imports.zenmoney.model.ImportStage
import app.moneta.imports.zenmoney.model.RecurringCandidate

enum class FetchErrorUi { UNAUTHORIZED, NETWORK, SERVER, INVALID_RESPONSE }

enum class ImportFailure { PREPARE_FAILED, WRITE_FAILED }

sealed interface ImportUiState {
    data class TokenInput(
        val hasSavedToken: Boolean,
        val error: FetchErrorUi? = null,
    ) : ImportUiState

    data object Loading : ImportUiState

    data class RuleSelection(
        val candidates: List<RecurringCandidate>,
        val selected: Set<String>,
    ) : ImportUiState

    data class Importing(
        val stage: ImportStage,
        val done: Int,
        val total: Int,
        val finished: Map<ImportStage, Int> = emptyMap(),
    ) : ImportUiState

    data class Summary(
        val report: ImportReport,
        val accountNames: Map<AccountId, String> = emptyMap(),
    ) : ImportUiState

    data class Failed(val reason: ImportFailure) : ImportUiState
}
