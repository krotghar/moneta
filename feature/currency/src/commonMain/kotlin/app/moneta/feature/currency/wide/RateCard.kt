package app.moneta.feature.currency.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtDateFormField
import app.moneta.core.designsystem.component.MtFormHeader
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.RateSource
import app.moneta.feature.currency.ui.formatDate
import app.moneta.feature.currency.ui.formatRate
import app.moneta.feature.currency.ui.historyNoticeText
import app.moneta.feature.currency.ui.manualRateErrorText
import app.moneta.feature.currency.ui.sourceLabel

/** The card of a currency: its rate, the manual rate of a day and the last year, where a click picks the day. */
@Composable
internal fun RateCard(model: CurrencyCardViewModel, card: MtCardState<CurrencyCode>) {
    val state by model.state.collectAsStateWithLifecycle()
    val colors = MonetaTheme.colors
    val form = rememberMtFormState()
    // Ctrl/Cmd+Z now means this save, which has no step to undo yet, not the edit before.
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && form.saving }
    val symbol = currencySymbol(state.currency)
    val current = state.rates.firstOrNull()
    MtCardForm(
        title = "Курс ${state.currency.value}",
        dirty = state.dirty,
        onSave = { model.save(onSaved = { form.saved() }, onFailed = form::failed) },
        onClose = {
            model.discard()
            card.replace(null)
        },
        state = form,
        idleActions = {
            if (state.existing?.source == RateSource.MANUAL) {
                MtButton("Вернуть официальный курс", model::clear, variant = ButtonVariant.Text, icon = "history")
            }
        },
    ) {
        Column {
            Text(
                withCurrencyGlyphs("1 $symbol = " + if (current == null) "—" else "${formatRate(current.rate)} ֏"),
                style = MonetaTheme.amountTypography.large,
                color = colors.onSurface,
            )
            Text(
                if (current == null) "Курс ещё не загружен" else "${formatDate(current.date, state.today)} · ${sourceLabel(current.source)}",
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        MtFormHeader("Задать курс")
        MtDateFormField(
            "Дата",
            state.dateText,
            model::onDate,
            state.today,
            Modifier.formField(form, "date"),
            allowed = { it <= state.today },
            error = state.dateError,
        )
        MtTextFormField(
            label = state.date?.let { "Курс на ${formatDate(it, state.today)}" } ?: "Курс",
            value = state.input,
            onValueChange = model::onRate,
            modifier = Modifier.formField(form, "rate"),
            placeholder = "Курс, например 400,12",
            error = state.rateError?.let(::manualRateErrorText),
            hint = "Сколько драмов за 1 $symbol. Загрузка курсов ручной курс не перезапишет.",
            keyboardType = KeyboardType.Decimal,
        )
        state.notice?.let {
            Text(historyNoticeText(it), style = MonetaTheme.typography.bodySmall, color = colors.error)
        }
        MtFormHeader("За год")
        if (state.rates.isEmpty()) {
            Text(
                "История появится после первой загрузки курсов",
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        } else {
            // A year of days: its own scroll, with a height, inside the scroll of the form.
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(state.rates, key = { it.id.value.toString() }) { rate ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (rate.date == state.date) colors.secondaryContainer else Color.Transparent)
                            .clickable { model.pick(rate.date) }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(formatDate(rate.date, state.today), style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
                            Text(
                                sourceLabel(rate.source, short = true),
                                style = MonetaTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Text(
                            withCurrencyGlyphs("${formatRate(rate.rate)} ֏"),
                            style = MonetaTheme.amountTypography.medium,
                            color = colors.onSurface,
                        )
                    }
                }
            }
        }
    }
}
