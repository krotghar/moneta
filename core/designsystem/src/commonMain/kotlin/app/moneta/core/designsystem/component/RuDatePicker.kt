package app.moneta.core.designsystem.component

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Runs [content] with the Russian locale for the Material calendar, whatever the system locale is. */
@Composable
internal expect fun RussianLocale(content: @Composable () -> Unit)

/**
 * Material calendar dialog in Russian (month names, headline, accessibility texts) regardless of the system
 * locale. [confirmLabel] is the confirm button text; the dismiss button is «Отмена». [maxDate] — the last selectable
 * day, later ones are disabled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuDatePickerDialog(
    initial: LocalDate,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = "Готово",
    maxDate: LocalDate? = null,
) {
    MtOrdinaryKeys()
    RussianLocale {
        val selectable = if (maxDate == null) {
            object : SelectableDates {}
        } else {
            val maxMillis = maxDate.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= maxMillis
                override fun isSelectableYear(year: Int): Boolean = year <= maxDate.year
            }
        }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds(),
            selectableDates = selectable,
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                MtButton(confirmLabel, onClick = {
                    val picked = state.selectedDateMillis?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date }
                    if (picked != null) onPick(picked)
                    onDismiss()
                }, variant = ButtonVariant.Text)
            },
            dismissButton = { MtButton("Отмена", onClick = onDismiss, variant = ButtonVariant.Text) },
        ) {
            // Typed as a text, the date is in a field of its own: Esc of it closes the dialog too.
            MtFieldEscape { escape -> DatePicker(
                state,
                escape,
                title = { Text("Выберите дату", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp), style = MaterialTheme.typography.labelMedium) },
                headline = {
                    val date = state.selectedDateMillis?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date }
                    Text(
                        date?.let { "${it.day} ${RU_SHORT_MONTHS[it.month.ordinal]} ${it.year}" } ?: "Дата не выбрана",
                        Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.headlineLarge,
                    )
                },
            ) }
        }
    }
}

private val RU_SHORT_MONTHS = listOf("янв.", "февр.", "мар.", "апр.", "мая", "июн.", "июл.", "авг.", "сент.", "окт.", "нояб.", "дек.")
