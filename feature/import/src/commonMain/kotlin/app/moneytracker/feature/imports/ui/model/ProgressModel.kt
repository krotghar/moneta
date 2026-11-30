package app.moneytracker.feature.imports.ui.model

import app.moneytracker.core.designsystem.format.groupThousands
import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.imports.zenmoney.model.ImportStage

internal enum class StepStatus { DONE, ACTIVE, WAITING }

internal data class ProgressStep(
    val title: String,
    val note: String?,
    val status: StepStatus,
    val count: String?,
)

internal data class ProgressModel(
    val title: String,
    /** Share of the operations stage, `null` while the progress is indeterminate. */
    val fraction: Float?,
    val percent: Int?,
    val counter: String?,
    val steps: List<ProgressStep>,
    val showRulesNotice: Boolean,
)

private enum class StepRow(
    val title: String,
    val note: String?,
    val activeTitle: String,
    val stages: List<ImportStage>,
) {
    LOAD("Данные из Дзен-мани", "полная выгрузка", "Загружаем данные из Дзен-мани", emptyList()),
    ACCOUNTS(
        "Счета",
        "и основная валюта бюджета",
        "Переносим счета",
        listOf(ImportStage.SETTINGS, ImportStage.ACCOUNTS),
    ),
    CATEGORIES(
        "Категории и метки",
        null,
        "Переносим категории и метки",
        listOf(ImportStage.CATEGORIES, ImportStage.LABELS),
    ),
    PAYEES("Получатели", "магазины, кафе, люди", "Переносим получателей", listOf(ImportStage.PAYEES)),
    RECURRING("Правила регулярных", "на ваш выбор", "Переносим правила регулярных", listOf(ImportStage.RECURRING)),
    OPERATIONS("Операции", null, "Переносим операции", listOf(ImportStage.OPERATIONS)),
    ALLOCATIONS(
        "Бюджеты",
        "вписанные суммы → распределено в конверты",
        "Переносим бюджеты",
        listOf(ImportStage.ALLOCATIONS),
    ),
    RATES("Курсы валют", "история для пересчёта", "Загружаем курсы валют", listOf(ImportStage.RATES)),
    BALANCE_CHECK("Проверка балансов", "сверка с Дзен-мани", "Проверяем балансы", listOf(ImportStage.BALANCE_CHECK)),
}

private const val FINISHING_TITLE = "Завершаем импорт"

private fun number(value: Int): String = groupThousands(value.toString())

/** Rows of the progress screen for [state]: `Loading` and `Importing`; any other state is shown as loading. */
internal fun progressModel(state: ImportUiState): ProgressModel {
    val importing = state as? ImportUiState.Importing
    val rows = StepRow.entries
    if (importing == null) {
        return ProgressModel(
            title = StepRow.LOAD.activeTitle,
            fraction = null,
            percent = null,
            counter = null,
            steps = rows.mapIndexed { index, row ->
                ProgressStep(row.title, row.note, if (index == 0) StepStatus.ACTIVE else StepStatus.WAITING, null)
            },
            showRulesNotice = state is ImportUiState.Loading,
        )
    }

    // The event of a stage arrives after it: done == total (and not the initial 0/0) means the stage is ready.
    val currentComplete = importing.done == importing.total &&
        !(importing.done == 0 && importing.finished.isEmpty())
    val completed = importing.finished.keys.toMutableSet().apply {
        addAll(ImportStage.entries.filter { it.ordinal < importing.stage.ordinal })
        if (currentComplete) add(importing.stage)
    }
    val rowDone = rows.map { row -> row == StepRow.LOAD || row.stages.all { it in completed } }
    val activeIndex = rowDone.indexOfFirst { !it }
    val operationsRunning = activeIndex >= 0 && rows[activeIndex] == StepRow.OPERATIONS &&
        importing.stage == ImportStage.OPERATIONS && importing.total > 0
    val operationsTotal = importing.finished[ImportStage.OPERATIONS]
        ?: importing.total.takeIf { importing.stage == ImportStage.OPERATIONS && currentComplete }

    val steps = rows.mapIndexed { index, row ->
        val status = when {
            rowDone[index] -> StepStatus.DONE
            index == activeIndex -> StepStatus.ACTIVE
            else -> StepStatus.WAITING
        }
        ProgressStep(row.title, row.note, status, stepCount(row, status, importing, operationsRunning, operationsTotal))
    }
    return ProgressModel(
        title = if (activeIndex >= 0) rows[activeIndex].activeTitle else FINISHING_TITLE,
        fraction = if (operationsRunning) importing.done.toFloat() / importing.total else null,
        percent = if (operationsRunning) (importing.done.toLong() * 100 / importing.total).toInt() else null,
        counter = if (operationsRunning) "${number(importing.done)} из ${number(importing.total)}" else null,
        steps = steps,
        showRulesNotice = false,
    )
}

private fun stepCount(
    row: StepRow,
    status: StepStatus,
    state: ImportUiState.Importing,
    operationsRunning: Boolean,
    operationsTotal: Int?,
): String? {
    if (row == StepRow.OPERATIONS) {
        return when {
            operationsRunning -> "${number(state.done)} / ${number(state.total)}"
            status == StepStatus.DONE -> operationsTotal?.let(::number)
            else -> null
        }
    }
    if (status != StepStatus.DONE) return null
    return when (row) {
        StepRow.ACCOUNTS -> state.finished[ImportStage.ACCOUNTS]
        StepRow.CATEGORIES -> {
            val parts = listOfNotNull(state.finished[ImportStage.CATEGORIES], state.finished[ImportStage.LABELS])
            if (parts.isEmpty()) null else parts.sum()
        }
        StepRow.PAYEES -> state.finished[ImportStage.PAYEES]
        StepRow.RECURRING -> state.finished[ImportStage.RECURRING]
        StepRow.ALLOCATIONS -> state.finished[ImportStage.ALLOCATIONS]
        StepRow.LOAD, StepRow.OPERATIONS, StepRow.RATES, StepRow.BALANCE_CHECK -> null
    }?.let(::number)
}
