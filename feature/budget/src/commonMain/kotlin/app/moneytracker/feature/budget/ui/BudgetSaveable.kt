package app.moneytracker.feature.budget.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import app.moneytracker.core.model.category.CategoryId
import kotlinx.datetime.YearMonth
import kotlin.uuid.Uuid

private const val FREE = "free"
private const val EXPECTED = "expected"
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
            is BudgetSheet.Envelope -> ENVELOPE_PREFIX + sheet.categoryId.value
        }
    },
    restore = { saved ->
        val sheet = when {
            saved == FREE -> BudgetSheet.Free
            saved == EXPECTED -> BudgetSheet.Expected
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
