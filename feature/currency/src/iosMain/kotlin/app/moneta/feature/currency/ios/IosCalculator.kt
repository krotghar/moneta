package app.moneta.feature.currency.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosCalcKeypad
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.TypedAmountLine
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.currency.calculator.CalculatorState
import app.moneta.feature.currency.calculator.CurrencyCalculatorViewModel
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** «Калькулятор валют»: a sum with arithmetic and the same sum in the other currencies; a touch of one makes it the source. */
class IosCalculatorScreen(koin: Koin) : IosScreen() {
    private val model: CurrencyCalculatorViewModel = keep("calculator", koin.get())

    /** Under the content, in a native bar. */
    val keypad: UIViewController = content(sheet = true) {
        // The native frame may be a hair higher.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { IosCalcKeypad(model::onKey) }
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        FormColumn(link) {
            Amount(state)
            Menus(state)
            if (!IosTheme.type.huge) Source(state)
            Box(Modifier.padding(top = 12.dp))
            state.rows.forEachIndexed { index, row ->
                IosListRow(
                    RowPlace.of(index, state.rows.size),
                    row.currency.value,
                    if (row.enabled) ({ select(row.currency) }) else null,
                    subtitle = row.sub,
                    amount = row.amount ?: "—",
                    amountColor = if (row.amount == null) IosTheme.colors.tertiary else IosTheme.colors.label,
                    sign = { CurrencySign(row.currency) },
                )
            }
            if (IosTheme.type.huge) Source(state)
        }
    }

    private fun select(currency: CurrencyCode) {
        Haptics.selection()
        model.selectSource(currency)
    }

    @Composable
    private fun Amount(state: CalculatorState) {
        // A note stands in place of the number after a division by zero.
        val number = state.valueText.any { it.isDigit() }
        val text = if (number && state.sourceSign.isNotEmpty()) "${state.valueText}\u00a0${state.sourceSign}" else state.valueText
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            TypedAmountLine(text, state.valueText == "0" && state.expressionText == null, listOfNotNull(spokenAmount(text), state.expressionText?.let(::spokenAmount)).joinToString(", "), least = 40f)
            // The line keeps its place: the list does not jump at the first sign.
            if (state.expressionText != null || !IosTheme.type.huge) IosText(
                state.expressionText ?: " ",
                IosTheme.type.subheadline.copy(textAlign = TextAlign.Center),
                IosTheme.colors.secondary,
                Modifier.clearAndSetSemantics {},
            )
        }
    }

    @Composable
    private fun Menus(state: CalculatorState) {
        if (state.loading) return
        val currencies = (listOf(state.source) + state.rows.filter { it.enabled }.map { it.currency }).sortedBy { it.value }
        val sources = state.sourceOptions.map { option -> MenuChoice("${option.name}, ${option.sub}", option.checked) { model.selectRateSource(option.source) } }
        val place = Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 6.dp)
        val menus = @Composable {
            Pick("Валюта, ${state.source.value}", state.source.value, currencies.map { MenuChoice("${it.value}, ${currencySymbol(it)}", it == state.source) { select(it) } })
            Pick("Источник курса, ${state.sourceName}", state.sourceName, sources)
        }
        if (IosTheme.type.large) {
            Column(place, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { menus() }
        } else {
            Row(place, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { menus() }
        }
    }

    /** Which rate and of which day. */
    @Composable
    private fun Source(state: CalculatorState) {
        if (state.loading) return
        WordsText(
            state.sourceCaption + if (state.rateAm) " · по данным rate.am" else "",
            IosTheme.type.footnote.copy(textAlign = TextAlign.Center),
            IosTheme.colors.secondary,
            Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 4.dp),
        )
    }

    @Composable
    private fun Pick(spoken: String, text: String, choices: List<MenuChoice>) = MenuAnchor(spoken, choices) {
        Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
            Row(
                Modifier.clip(CircleShape).background(IosTheme.colors.cell).heightIn(min = 36.dp).padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IosText(text, IosTheme.type.subheadline, IosTheme.colors.label, Modifier.weight(1f, fill = false), maxLines = if (IosTheme.type.large) 2 else 1)
                SfSymbol("chevron.up.chevron.down", 10f, IosTheme.colors.tertiary, bold = true)
            }
        }
    }
}
