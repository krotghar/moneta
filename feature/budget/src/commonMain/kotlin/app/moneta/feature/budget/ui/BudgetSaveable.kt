package app.moneta.feature.budget.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import app.moneta.core.model.category.CategoryId
import app.moneta.feature.budget.state.EnvelopeMove
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.MoveSide
import kotlinx.datetime.YearMonth
import kotlin.uuid.Uuid

private const val FREE = "free"
private const val EXPECTED = "expected"
private const val OVERSPENT = "overspent"
private const val ENVELOPE_PREFIX = "env:"
private const val SEPARATOR = '|'

private fun categoryIdOf(value: String): CategoryId? = runCatching { CategoryId(Uuid.parse(value)) }.getOrNull()

/** Keeps the open breakdown sheet across recreation. */
internal val BudgetSheetStateSaver: Saver<MutableState<BudgetSheet?>, String> = Saver(
    save = { state ->
        when (val sheet = state.value) {
            null -> null
            BudgetSheet.Free -> FREE
            BudgetSheet.Expected -> EXPECTED
            BudgetSheet.Overspent -> OVERSPENT
            is BudgetSheet.Envelope -> ENVELOPE_PREFIX + sheet.categoryId.value
        }
    },
    restore = { saved ->
        val sheet = when {
            saved == FREE -> BudgetSheet.Free
            saved == EXPECTED -> BudgetSheet.Expected
            saved == OVERSPENT -> BudgetSheet.Overspent
            saved.startsWith(ENVELOPE_PREFIX) -> categoryIdOf(saved.removePrefix(ENVELOPE_PREFIX))?.let { BudgetSheet.Envelope(it) }
            else -> null
        }
        mutableStateOf(sheet)
    },
)

/** Keeps the open amount edit sheet with the typed expression across recreation. */
internal val EnvelopeEditStateSaver: Saver<MutableState<EnvelopeEdit?>, String> = Saver(
    save = { state ->
        state.value?.let { listOf(it.categoryId.value, it.month, if (it.fresh) 1 else 0, it.text).joinToString(SEPARATOR.toString()) }
    },
    restore = { saved ->
        val parts = saved.split(SEPARATOR)
        val month = parts.getOrNull(1)?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
        val categoryId = parts.getOrNull(0)?.let(::categoryIdOf)
        val edit = if (parts.size == 4 && month != null && categoryId != null) EnvelopeEdit(categoryId, month, parts[3], fresh = parts[2] == "1") else null
        mutableStateOf(edit)
    },
)

/** Keeps the open «Распределить» across recreation: the month as `"YYYY-MM"`. */
internal val AllocateMonthStateSaver: Saver<MutableState<YearMonth?>, String> = Saver(
    save = { state -> state.value?.toString() },
    restore = { saved -> mutableStateOf(runCatching { YearMonth.parse(saved) }.getOrNull()) },
)

private fun MoveEnd?.saved(): String = when (this) {
    null -> ""
    MoveEnd.Free -> FREE
    is MoveEnd.Envelope -> categoryId.value.toString()
}

private fun moveEndOf(saved: String): MoveEnd? = if (saved == FREE) MoveEnd.Free else categoryIdOf(saved)?.let { MoveEnd.Envelope(it) }

/** Keeps the open move sheet: month, ends, the end being chosen and the typed expression. */
internal val EnvelopeMoveStateSaver: Saver<MutableState<EnvelopeMove?>, String> = Saver(
    save = { state ->
        state.value?.let {
            listOf(it.month, it.from.saved(), it.to.saved(), if (it.fresh) 1 else 0, it.picking?.name.orEmpty(), if (it.attempted) 1 else 0, it.seed, it.text)
                .joinToString(SEPARATOR.toString())
        }
    },
    restore = { saved ->
        val parts = saved.split(SEPARATOR, limit = 8)
        val month = parts.getOrNull(0)?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
        val move = if (parts.size == 8 && month != null) {
            EnvelopeMove(
                month = month,
                from = moveEndOf(parts[1]),
                to = moveEndOf(parts[2]),
                text = parts[7],
                fresh = parts[3] == "1",
                picking = MoveSide.entries.firstOrNull { it.name == parts[4] },
                attempted = parts[5] == "1",
                seed = parts[6],
            )
        } else {
            null
        }
        mutableStateOf(move)
    },
)
