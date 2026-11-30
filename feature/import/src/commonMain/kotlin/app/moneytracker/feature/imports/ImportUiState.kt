package app.moneytracker.feature.imports

import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.ImportStage
import app.moneytracker.imports.zenmoney.model.RecurringCandidate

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
    ) : ImportUiState

    data class Summary(val report: ImportReport) : ImportUiState

    data class Failed(val reason: ImportFailure) : ImportUiState
}
