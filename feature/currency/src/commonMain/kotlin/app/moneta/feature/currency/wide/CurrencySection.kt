package app.moneta.feature.currency.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtFormPair
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtSectionEmpty
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.RateSource
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.di.rateSourcesReachable
import app.moneta.feature.currency.calculator.CalcExpression
import app.moneta.feature.currency.calculator.CalcResult
import app.moneta.feature.currency.calculator.CalculatorState
import app.moneta.feature.currency.calculator.CurrencyCalculatorViewModel
import app.moneta.feature.currency.rates.CurrencyRatesState
import app.moneta.feature.currency.rates.CurrencyRatesViewModel
import app.moneta.feature.currency.rates.RefreshStatus
import app.moneta.feature.currency.ui.formatDate
import app.moneta.feature.currency.ui.formatRate
import app.moneta.feature.currency.ui.refreshStatusText
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The cards stand side by side from this width of the space left by the currency card. */
private val TwoColumnsMinWidth = 700.dp

private const val RATE_AM_URL = "https://rate.am"

private val CurrencySaver = Saver<CurrencyCode?, String>(
    save = { it?.value.orEmpty() },
    restore = { if (it.isEmpty()) null else CurrencyCode(it) },
)

/**
 * Currencies of a wide window: the converter and the rates, the history and the manual rate of one currency in the card
 * beside. [start] opens with that card; closing it calls [onStartClosed].
 */
@Composable
fun CurrencySection(header: MtSectionHeaderSlot, start: CurrencyCode? = null, onStartClosed: () -> Unit = {}) {
    val rates: CurrencyRatesViewModel = koinViewModel()
    CurrencyWideContent(
        header = header,
        rates = rates,
        calculator = koinViewModel(),
        cardModel = { currency -> koinViewModel<CurrencyCardViewModel> { parametersOf(currency) } },
        // The browser gets the rates only from the sync server: there is nothing to refresh by hand.
        onRefresh = if (rateSourcesReachable) rates::refresh else null,
        start = start,
        onStartClosed = onStartClosed,
    )
}

/** [CurrencySection] with its view models given. */
@Composable
internal fun CurrencyWideContent(
    header: MtSectionHeaderSlot,
    rates: CurrencyRatesViewModel,
    calculator: CurrencyCalculatorViewModel,
    cardModel: @Composable (CurrencyCode) -> CurrencyCardViewModel,
    onRefresh: (() -> Unit)?,
    start: CurrencyCode? = null,
    onStartClosed: () -> Unit = {},
) {
    val ratesState by rates.state.collectAsStateWithLifecycle()
    val calculatorState by calculator.state.collectAsStateWithLifecycle()
    val typed by calculator.typed.collectAsStateWithLifecycle()
    val card = rememberMtCardState(CurrencySaver, start)
    if (start != null) LaunchedEffect(card.shown) { if (card.shown == null) onStartClosed() }
    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        if (ratesState.loaded && ratesState.rows.isEmpty() && card.shown == null) {
            // Nothing to open a card for: no column for it either.
            Column(Modifier.fillMaxSize()) {
                header {}
                MtSectionEmpty(
                    icon = "currency_exchange",
                    title = "Курсы не нужны",
                    text = "Они появятся, когда будет счёт в другой валюте.",
                )
            }
        } else {
            // The header is over the list only: the card takes the whole height and stays put between the tabs.
            MtCardLayout(
                state = card,
                main = {
                    Column(Modifier.fillMaxSize()) {
                        header {}
                        if (ratesState.loaded) {
                            Overview(
                                calculator = { Converter(calculatorState, typed, calculator) },
                                rates = { Rates(ratesState, card, onRefresh) },
                            )
                        }
                    }
                },
                card = { RateCard(cardModel(it), card) },
                empty = {
                    Text(
                        "Щёлкните по курсу: здесь будут его история и ручная правка.",
                        Modifier.padding(16.dp),
                        style = MonetaTheme.typography.bodyMedium,
                        color = MonetaTheme.colors.onSurfaceVariant,
                    )
                },
            )
        }
    }
}

@Composable
private fun Overview(calculator: @Composable () -> Unit, rates: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = maxWidth >= TwoColumnsMinWidth
        val scrolled = Modifier.verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp)
        if (columns) {
            Row(scrolled, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) { calculator() }
                Column(Modifier.weight(1f)) { rates() }
            }
        } else {
            Column(scrolled, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                calculator()
                rates()
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainerLow)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f),
                style = MonetaTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
            )
            action?.invoke()
        }
        content()
    }
}

@Composable
private fun Note(text: String, color: Color = MonetaTheme.colors.onSurfaceVariant) {
    Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.bodySmall, color = color)
}

@Composable
private fun Converter(state: CalculatorState, typed: String, calculator: CurrencyCalculatorViewModel) {
    val colors = MonetaTheme.colors
    val expression = CalcExpression.parse(typed)
    val error = when {
        expression == null -> "Не разобрать выражение"
        expression.evaluate() == CalcResult.DivisionByZero -> "На ноль не делится"
        else -> null
    }
    SectionCard("Пересчитать") {
        val currencies = (listOf(state.source) + state.rows.filter { it.enabled }.map { it.currency })
            .sortedWith(compareBy({ it != RatesCalendar.AMD }, { it.value }))
        MtFormPair {
            MtTextFormField("Сумма", typed, calculator::onText, Modifier.weight(1f), placeholder = "0", error = error)
            MtMenuFormField(
                "Валюта",
                state.source.value,
                currencies.map { currency ->
                    MtMenuEntry.Item(currency.value, selected = currency == state.source) { calculator.selectSource(currency) }
                },
                Modifier.weight(1f),
                enabled = !state.loading,
            )
        }
        if (error == null && state.expressionText != null) Note("= ${state.valueText} ${state.sourceSign}", colors.onSurface)
        if (state.loading) CircularProgressIndicator(color = colors.primary)
        Column {
            state.rows.forEach { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = row.enabled) { calculator.selectSource(row.currency) }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(row.currency.value, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
                        Note(row.sub)
                    }
                    Text(
                        withCurrencyGlyphs(row.amount ?: "—"),
                        style = MonetaTheme.amountTypography.medium,
                        color = if (row.amount == null) colors.onSurfaceVariant else colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Note("Можно считать прямо в поле: 45*3+12")
        MtMenuFormField(
            "Источник курса",
            state.sourceName,
            state.sourceOptions.map { option ->
                MtMenuEntry.Item("${option.name} · ${option.sub}", selected = option.checked) {
                    calculator.selectRateSource(option.source)
                }
            },
            hint = state.sourceCaption.ifEmpty { null },
        )
        if (state.rateAm) {
            val link = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline))
            Text(
                buildAnnotatedString { withLink(LinkAnnotation.Url(RATE_AM_URL, link)) { append("по данным rate.am") } },
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Rates(state: CurrencyRatesState, card: MtCardState<CurrencyCode>, onRefresh: (() -> Unit)?) {
    val colors = MonetaTheme.colors
    val inProgress = state.refresh == RefreshStatus.InProgress
    val refresh: (@Composable () -> Unit)? = onRefresh?.let {
        { MtButton("Обновить", it, variant = ButtonVariant.Text, icon = "sync", enabled = !inProgress) }
    }
    SectionCard("Курсы ЦБ Армении", action = refresh) {
        if (inProgress) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.primary)
        Column {
            state.rows.forEach { row ->
                val rate = row.rate
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (card.shown == row.currency) colors.secondaryContainer else Color.Transparent)
                        .clickable { card.show(row.currency) }
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        withCurrencyGlyphs("1 ${currencySymbol(row.currency)}"),
                        style = MonetaTheme.typography.bodyMedium,
                        color = colors.onSurface,
                    )
                    if (rate?.source == RateSource.MANUAL) {
                        MtIcon(MtIcons.MANUAL, contentDescription = "Изменён вручную", size = 14.dp, tint = colors.onSurfaceVariant)
                    }
                    Text(
                        withCurrencyGlyphs(if (rate == null) "курса ещё нет" else "${formatRate(rate.rate)} ֏"),
                        Modifier.weight(1f),
                        style = MonetaTheme.amountTypography.medium,
                        color = colors.onSurface,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                    )
                }
            }
        }
        val date = state.rows.mapNotNull { it.rate?.date }.maxOrNull()
        val hint = "Щелчок по курсу открывает его историю и ручную правку."
        Note(if (date == null) hint else "На ${formatDate(date, state.today)}. $hint")
        if (onRefresh != null && state.refresh != RefreshStatus.Idle) {
            val status = refreshStatusText(state.refresh, state.today)
            Note(status.text, if (status.isError) colors.error else colors.onSurfaceVariant)
        }
    }
}
