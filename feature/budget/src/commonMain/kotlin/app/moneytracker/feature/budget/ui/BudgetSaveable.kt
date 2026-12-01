package app.moneytracker.feature.budget.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import app.moneytracker.core.model.category.CategoryId
import kotlinx.datetime.YearMonth
import kotlin.uuid.Uuid

private const val FREE = "free"
private const val ENVELOPE_PREFIX = "env:"
private const val NONE = "-"
private const val SEPARATOR = '|'

internal fun Endpoint?.encode(): String = when (this) {
    null -> NONE
    Endpoint.Free -> FREE
    is Endpoint.Envelope -> ENVELOPE_PREFIX + categoryId.value
}

internal fun decodeEndpoint(value: String): Endpoint? = when {
    value == FREE -> Endpoint.Free
    value.startsWith(ENVELOPE_PREFIX) ->
        runCatching { Endpoint.Envelope(CategoryId(Uuid.parse(value.removePrefix(ENVELOPE_PREFIX)))) }.getOrNull()
    else -> null
}

/** Keeps the open «Деньги в конверт» across recreation, e.g. a rotation on Android. */
internal val MoveRequestStateSaver: Saver<MutableState<MoveRequest?>, String> = Saver(
    save = { state ->
        state.value?.let { listOf(it.from.encode(), it.to.encode(), it.amountMinor?.toString() ?: NONE).joinToString(SEPARATOR.toString()) }
    },
    restore = { saved ->
        val parts = saved.split(SEPARATOR)
        val request = if (parts.size == 3) MoveRequest(decodeEndpoint(parts[0]), decodeEndpoint(parts[1]), parts[2].toLongOrNull()) else null
        mutableStateOf(request)
    },
)

/** Keeps the open breakdown sheet across recreation. */
internal val BudgetSheetStateSaver: Saver<MutableState<BudgetSheet?>, String> = Saver(
    save = { state ->
        when (val sheet = state.value) {
            null -> null
            BudgetSheet.Free -> FREE
            is BudgetSheet.Envelope -> ENVELOPE_PREFIX + sheet.categoryId.value
        }
    },
    restore = { saved ->
        val sheet = when (val endpoint = decodeEndpoint(saved)) {
            Endpoint.Free -> BudgetSheet.Free
            is Endpoint.Envelope -> BudgetSheet.Envelope(endpoint.categoryId)
            null -> null
        }
        mutableStateOf(sheet)
    },
)

/** Keeps a chosen side of «Деньги в конверт». */
internal val EndpointStateSaver: Saver<MutableState<Endpoint?>, String> = Saver(
    save = { state -> state.value.encode() },
    restore = { saved -> mutableStateOf(decodeEndpoint(saved)) },
)

/** Keeps the open «Распределить» across recreation: the month as `"YYYY-MM"`. */
internal val AllocateMonthStateSaver: Saver<MutableState<YearMonth?>, String> = Saver(
    save = { state -> state.value?.toString() },
    restore = { saved -> mutableStateOf(runCatching { YearMonth.parse(saved) }.getOrNull()) },
)
