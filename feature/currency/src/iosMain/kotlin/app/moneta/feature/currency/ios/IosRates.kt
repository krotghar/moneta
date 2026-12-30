package app.moneta.feature.currency.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.FieldKeyboard
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosFormPage
import app.moneta.core.designsystem.ios.IosHero
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosPageBar
import app.moneta.core.designsystem.ios.IosPageDate
import app.moneta.core.designsystem.ios.IosPageHost
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.theme.CATEGORY_CIRCLE_ALPHA
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.RateSource
import app.moneta.feature.currency.rates.CurrencyRatesState
import app.moneta.feature.currency.rates.CurrencyRatesViewModel
import app.moneta.feature.currency.rates.RefreshStatus
import app.moneta.feature.currency.ui.formatDate
import app.moneta.feature.currency.ui.formatRate
import app.moneta.feature.currency.ui.historyNoticeText
import app.moneta.feature.currency.ui.manualRateErrorText
import app.moneta.feature.currency.ui.refreshStatusText
import app.moneta.feature.currency.ui.sourceLabel
import app.moneta.feature.currency.wide.CurrencyCardState
import app.moneta.feature.currency.wide.CurrencyCardViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController

internal sealed interface RateItem : LinkedItem {
    data class Problem(val text: String) : RateItem {
        override val key = "problem"
        override val height = 68f
    }

    data class Title(val title: String, val note: String?) : RateItem {
        override val key = "title"
        override val height = 51f
    }

    data class Rate(val currency: CurrencyCode, val rate: String, val source: String?, val place: RowPlace) : RateItem {
        override val key = currency.value
        override val height = 62f
    }

    data class Hero(val caption: String, val rate: String) : RateItem {
        override val key = "hero"
        override val height = 82f
    }

    data class Chart(val rates: List<ExchangeRate>, val spoken: String) : RateItem {
        override val key = "chart"
        override val height = 222f
    }

    data class Day(val date: LocalDate, val title: String, val rate: String, val source: String, val place: RowPlace) : RateItem {
        override val key = date.toString()
        override val height = 62f
    }

    data class Empty(val title: String) : RateItem {
        override val key = "empty"
        override val height = 380f
    }

    data object End : RateItem {
        override val key = "end"
        override val height = 24f
    }
}

private fun drams(rate: ExchangeRate) = "${formatRate(rate.rate)}\u00a0֏"

/** «сегодня» in the title is the day of the newest rate; a row says its own day when it is another. */
internal fun rateItems(state: CurrencyRatesState): List<RateItem> = buildList {
    if (!state.loaded) return@buildList
    val status = refreshStatusText(state.refresh, state.today)
    if (status.isError) add(RateItem.Problem(status.text))
    if (state.rows.isEmpty()) return@buildList Unit.also { add(RateItem.Empty("Счетов в другой валюте нет")) }
    val newest = state.rows.mapNotNull { it.rate?.date }.maxOrNull()
    add(RateItem.Title("К драму", newest?.let { if (it == state.today) "сегодня" else "на ${formatDate(it, state.today)}" }))
    state.rows.forEachIndexed { index, row ->
        val rate = row.rate
        val source = rate?.let { listOfNotNull(sourceLabel(it.source, short = true), formatDate(it.date, state.today).takeIf { _ -> it.date != newest }).joinToString(" · ") }
        add(RateItem.Rate(row.currency, rate?.let(::drams) ?: "—", source ?: "курса ещё нет", RowPlace.of(index, state.rows.size)))
    }
    add(RateItem.End)
}

/** The hero, the year as a line and the days one by one. */
internal fun historyItems(state: CurrencyCardState): List<RateItem> = buildList {
    val newest = state.rates.firstOrNull() ?: return listOf(RateItem.Empty("Курса ещё нет"))
    add(RateItem.Hero(RuDates.dayHeader(newest.date, state.today).replaceFirstChar { it.lowercase() }, drams(newest)))
    if (state.rates.size > 1) {
        val (low, high) = state.rates.minBy { it.rate } to state.rates.maxBy { it.rate }
        add(RateItem.Chart(state.rates.asReversed(), "График. Самый низкий ${formatRate(low.rate)}, ${formatDate(low.date, state.today)}. Самый высокий ${formatRate(high.rate)}, ${formatDate(high.date, state.today)}"))
    }
    add(RateItem.Title("По дням", null))
    state.rates.forEachIndexed { index, rate ->
        add(RateItem.Day(rate.date, RuDates.dayHeader(rate.date, state.today), drams(rate), sourceLabel(rate.source, short = true), RowPlace.of(index, state.rates.size)))
    }
    add(RateItem.End)
}

/** The rates and the day come together, after the first frame. */
private val CurrencyCardState.loaded: Boolean get() = today.year >= 2000

/** «Курсы валют»: the current rates to the dram. [onRefreshing] — a refresh has started or ended. */
class IosRatesScreen(koin: Koin, private val openRate: (String) -> Unit) : IosScreen() {
    private val model: CurrencyRatesViewModel = keep("rates", koin.get())

    var onRefreshing: (Boolean) -> Unit = {}

    init {
        scope.launch { model.state.map { it.refresh == RefreshStatus.InProgress }.distinctUntilChanged().collect { onRefreshing(it) } }
    }

    fun refresh() = model.refresh()

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        val items = remember(state) { rateItems(state) }
        LinkedList(link, items) { items(items, key = { it.key }, contentType = { it::class }) { Item(it, model::refresh) { currency -> openRate(currency) } } }
    }
}

/** One currency: the year and the days. [openForm] gets a day «2026-12-24». */
class IosRateScreen(koin: Koin, code: String, private val openForm: (String?) -> Unit) : IosScreen() {
    private val model: CurrencyCardViewModel = keep("card", koin.get { parametersOf(CurrencyCode(code)) })

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        if (!state.loaded) return@content
        val items = remember(state) { historyItems(state) }
        LinkedList(link, items) { items(items, key = { it.key }, contentType = { it::class }) { Item(it, {}, { day -> openForm(day) }) } }
    }
}

@Composable
private fun Item(item: RateItem, onRetry: () -> Unit, onOpen: (String) -> Unit) {
    when (item) {
        is RateItem.Problem -> Problem(item.text, onRetry)
        is RateItem.Title -> GroupHeader(item.title, item.note)
        is RateItem.Rate -> IosListRow(
            item.place, item.currency.value, { onOpen(item.currency.value) },
            subtitle = item.source, amount = item.rate, sign = { CurrencySign(item.currency) },
        )
        is RateItem.Hero -> IosHero(item.caption, item.rate)
        is RateItem.Chart -> GroupCell(RowPlace.Single) { RateChart(item.rates, item.spoken, Modifier.padding(16.dp)) }
        is RateItem.Day -> IosListRow(item.place, item.title, { onOpen(item.date.toString()) }, subtitle = item.source, amount = item.rate)
        is RateItem.Empty -> EmptyNote("currency_exchange", item.title)
        RateItem.End -> Box(Modifier.height(item.height.dp))
    }
}

@Composable
private fun Problem(text: String, onRetry: () -> Unit) = Box(Modifier.padding(top = 8.dp)) {
    GroupCell(RowPlace.Single) {
        PressableRow(null) {
            MtIcon("cloud_off", size = 24.dp, tint = IosTheme.colors.red)
            WordsText(text, IosTheme.type.body, IosTheme.colors.label, Modifier.weight(1f))
            CapsuleButton("Повторить", onRetry, small = true)
        }
    }
}

/** The sign of a currency in a circle; a code without a sign is small. */
@Composable
internal fun CurrencySign(currency: CurrencyCode) {
    if (IosTheme.type.huge) return
    val ink = IosTheme.colors.category(CategoryColor.entries[SIGN_COLOR])
    val sign = currencySymbol(currency)
    Box(Modifier.size(IosMetrics.Avatar).background(ink.copy(alpha = CATEGORY_CIRCLE_ALPHA), CircleShape), contentAlignment = Alignment.Center) {
        IosText(sign, TextStyle(fontSize = if (sign.length > 1) 10.sp else 15.sp, fontWeight = FontWeight.SemiBold), ink)
    }
}

private const val SIGN_COLOR = 6

/** The rate of a day set by hand; [day] is «2026-12-24», `null` — today. */
class IosRatePage(koin: Koin, code: String, day: String?, host: IosPageHost) : IosFormPage(host) {
    private val currency = CurrencyCode(code)
    private val model: CurrencyCardViewModel = keep("card", koin.get { parametersOf(currency) })
    private var saving by mutableStateOf(false)

    init {
        day?.let { model.pick(LocalDate.parse(it)) }
    }

    private fun tellNotice() = model.state.value.notice?.let { host.showMessage(historyNoticeText(it)) }

    override fun save() {
        if (saving) return
        saving = true
        model.save(
            onSaved = {
                Haptics.success()
                host.close()
            },
            onFailed = {
                saving = false
                val state = model.state.value
                val wrong = state.rateError?.let(::manualRateErrorText) ?: state.dateError
                if (wrong != null) host.showMessage(wrong) else tellNotice()
            },
        )
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        val bar = IosPageBar("Курс ${currency.value}", canSave = state.dirty && state.input.isNotBlank(), edited = state.dirty, saving = saving)
        LaunchedEffect(bar) { host.showPageBar(bar) }
        val date = state.date?.takeIf { state.loaded } ?: return@content
        FormColumn(link) {
            FormGroup(
                {
                    ValueRow("Дата", RuDates.dayHeader(date, state.today), {
                        host.openPageDate(IosPageDate("Дата", date.toString(), state.today.toString()) { model.pick(LocalDate.parse(it)) })
                    }, chevron = false)
                },
                {
                    FieldRow(
                        "Драмов за 1\u00a0${currencySymbol(currency)}", state.input, model::onRate,
                        keyboard = FieldKeyboard.Decimal, wrong = state.rateError != null,
                        // The cursor would stand before a rate that is there.
                        takesFocus = state.input.isEmpty(),
                    )
                },
            )
            if (state.existing?.source == RateSource.MANUAL) FormGroup({ ActionRow("Вернуть официальный курс", onClick = { model.clear(::tellNotice) }) })
        }
    }
}
