package app.moneta.feature.reconcile.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId

enum class ReconcilePage { Start, Result }

enum class ReconcileTab { MissingApp, MissingStatement, Matched }

/** A chip of the account row; [icon] is the Material Symbols name of the account type. */
data class AccountChipUi(val id: AccountId, val name: String, val icon: String)

/** The file card of the start screen. */
sealed interface FileUi {
    data object Empty : FileUi
    data object Loading : FileUi

    data class Loaded(
        val fileName: String,
        /** «карта ····4821 · 87 операций». */
        val subtitle: String,
        /** Label and value pairs of the card table; [FileLine.kind] colours the value. */
        val lines: List<FileLine>,
    ) : FileUi

    data class Error(val title: String, val text: String?) : FileUi
}

data class FileLine(val label: String, val value: String, val kind: FileLineKind)

enum class FileLineKind { Text, Amount, Income }

/** The balances block of the result screen. [differenceAmount] is a magnitude, the direction is in [caption]. */
data class SummaryUi(
    val statementLabel: String,
    val statementAmount: String,
    val appLabel: String,
    val appAmount: String,
    val differenceLabel: String,
    val differenceAmount: String,
    val balanced: Boolean,
    val caption: String?,
)

/** A statement row of the tab «Нет в прил.». */
data class MissingAppRowUi(
    val index: Int,
    val title: String,
    val subtitle: String,
    val amount: String,
    val icon: String,
    /** The «Похоже на…» plate. */
    val hint: String?,
)

/** An operation of the app, seen from the account of the reconciliation. [amount] is a magnitude. */
data class OperationUi(
    val id: OperationId,
    val title: String,
    val subtitle: String,
    val avatar: OperationAvatar,
    val amount: Money,
    val amountKind: AmountKind,
    /** Signed amount text of the lists. */
    val signedAmount: String,
    val reconciled: Boolean,
)

data class MissingAppTab(val header: String, val rows: List<MissingAppRowUi>)

data class MissingStatementTab(val header: String, val rows: List<OperationUi>)

data class MatchedTab(
    val header: String,
    /** The rows shown now: the first few, or all of them after «Ещё N операций». */
    val rows: List<OperationUi>,
    val hiddenCount: Int,
    /** The matched operations without the mark, the target of «Отметить в ленте · N». */
    val pendingIds: Set<OperationId>,
)

data class ResultUi(
    val toolbarSubtitle: String,
    val summary: SummaryUi,
    val tabLabels: List<String>,
    val tab: ReconcileTab,
    val missingApp: MissingAppTab,
    val missingStatement: MissingStatementTab,
    val matched: MatchedTab,
)

/** The bottom sheet with the actions of one row. */
sealed interface SheetUi {
    /** A statement row without an operation in the app. */
    data class MissingApp(
        val index: Int,
        val name: String,
        val total: String,
        val dateText: String,
        val dateNote: String?,
        val amountText: String,
        val details: String,
        val candidate: OperationUi?,
        val linkText: String?,
    ) : SheetUi

    /** An operation of the app without a row in the statement. */
    data class MissingStatement(
        val operation: OperationUi,
        val notes: List<String>,
        val moveTargets: List<AccountChipUi>,
    ) : SheetUi
}

data class ReconcileUiState(
    val accounts: List<AccountChipUi> = emptyList(),
    val selectedAccountId: AccountId? = null,
    val file: FileUi = FileUi.Empty,
    val page: ReconcilePage = ReconcilePage.Start,
    val canCompare: Boolean = false,
    val result: ResultUi? = null,
    val sheet: SheetUi? = null,
)
