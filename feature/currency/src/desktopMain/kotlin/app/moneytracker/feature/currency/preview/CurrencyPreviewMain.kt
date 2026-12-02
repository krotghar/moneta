package app.moneytracker.feature.currency.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.moneytracker.core.designsystem.component.CalcKey
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.RefreshResult
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.feature.currency.calculator.BankQuotes
import app.moneytracker.feature.currency.calculator.CalcExpression
import app.moneytracker.feature.currency.calculator.CalcRateSource
import app.moneytracker.feature.currency.calculator.CalcSourceOptionUi
import app.moneytracker.feature.currency.calculator.buildCalculatorState
import app.moneytracker.feature.currency.calculator.CurrencyCalculatorContent
import app.moneytracker.feature.currency.history.CurrencyHistoryContent
import app.moneytracker.feature.currency.history.CurrencyHistoryState
import app.moneytracker.feature.currency.history.ManualRateError
import app.moneytracker.feature.currency.history.ManualRateForm
import app.moneytracker.feature.currency.rates.CurrencyRateRow
import app.moneytracker.feature.currency.rates.CurrencyRatesContent
import app.moneytracker.feature.currency.rates.CurrencyRatesState
import app.moneytracker.feature.currency.rates.RefreshStatus
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.DatePeriod
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.time.Instant
import kotlin.uuid.Uuid

// Synthetic data only: made-up rates, no user data.
private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val GEL = CurrencyCode("GEL")
private val JPY = CurrencyCode("JPY")
private val today = LocalDate(2030, 5, 20)
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.NIL))
private var nextId = 1L

private fun rate(currency: CurrencyCode, date: LocalDate, value: String, source: RateSource = RateSource.CBA) =
    ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, nextId++)), date, currency, AMD, FixedDecimal.parse(value), source, meta)

private val rows = listOf(
    CurrencyRateRow(EUR, rate(EUR, LocalDate(2030, 5, 17), "432.18")),
    CurrencyRateRow(GEL, rate(GEL, today, "145.2", RateSource.MARKET)),
    CurrencyRateRow(JPY, rate(JPY, LocalDate(2030, 5, 17), "2.5678")),
    CurrencyRateRow(CurrencyCode("KZT"), null),
    CurrencyRateRow(USD, rate(USD, today, "401", RateSource.MANUAL)),
)

private val history = (0 until 9).map { back ->
    val date = today.minus(DatePeriod(days = back))
    when (back) {
        0 -> rate(USD, date, "401", RateSource.MANUAL)
        3 -> rate(USD, date, "399.8512345678", RateSource.MARKET)
        else -> rate(USD, date, (39_650 + back * 37).let { "${it / 100}.${(it % 100).toString().padStart(2, '0')}" })
    }
}

private val screens: List<Pair<String, @Composable () -> Unit>> = listOf(
    "rates-updated" to {
        CurrencyRatesContent(
            CurrencyRatesState(
                rows,
                RefreshStatus.Finished(
                    RefreshResult.Updated(LocalDate(2030, 5, 17), setOf(EUR, JPY), setOf(GEL), emptySet(), null),
                ),
                today,
            ),
            onBack = {}, onRefresh = {}, onOpenCurrency = {}, onOpenCalculator = {},
        )
    },
    "rates-progress" to {
        CurrencyRatesContent(CurrencyRatesState(rows, RefreshStatus.InProgress, today), {}, {}, {}, {})
    },
    "rates-failed" to {
        CurrencyRatesContent(
            CurrencyRatesState(emptyList(), RefreshStatus.Finished(RefreshResult.Failed(RuntimeException())), today),
            {}, {}, {}, {},
        )
    },
    "calc-expression" to { CalcPreview(listOf(CalcKey.Digit(1), CalcKey.Digit(0), CalcKey.Digit(0), CalcKey.Times, CalcKey.Digit(3))) },
    "calc-result" to {
        CalcPreview(listOf(CalcKey.Digit(1), CalcKey.Digit(0), CalcKey.Digit(0), CalcKey.Times, CalcKey.Digit(3), CalcKey.Equals))
    },
    "calc-bank" to { CalcBankPreview(listOf(CalcKey.Digit(1), CalcKey.Digit(0), CalcKey.Digit(0))) },
    "calc-div-zero" to { CalcPreview(listOf(CalcKey.Digit(5), CalcKey.Divide, CalcKey.Digit(0))) },
    "history" to {
        CurrencyHistoryContent(CurrencyHistoryState(USD, today, history, null), {}, { _, _ -> null }, {}, {})
    },
    "manual-edit" to {
        Box(Modifier.fillMaxSize().background(MoneyTrackerTheme.colors.scrim)) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(MtShapes.sheet)
                    .background(MoneyTrackerTheme.colors.surfaceContainerLow),
            ) {
                Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(32.dp, 4.dp).clip(MtShapes.full).background(MoneyTrackerTheme.colors.onSurfaceVariant))
                }
                ManualRateForm(USD, "Курс на 20 мая", "40O,5", ManualRateError.NOT_A_NUMBER, true, {}, {}, {}, {})
                Spacer(Modifier.height(16.dp))
            }
        }
    },
)

private val calcRates: Map<CurrencyCode, ExchangeRate?> = rows.associate { it.currency to it.rate }

/** The calculator on USD with the [keys] pressed; the state is built by the same function as in the view model. */
@Composable
private fun CalcPreview(keys: List<CalcKey>) {
    val expression = keys.fold(CalcExpression()) { acc, key -> acc.press(key) }
    CurrencyCalculatorContent(
        buildCalculatorState(calcRates, expression, USD, today),
        onBack = {}, onKey = {}, onSelect = {},
    )
}

private val ardshinQuotes = BankQuotes(
    bank = Bank.ARDSHINBANK,
    type = BankRateType.NONCASH,
    date = today.minus(DatePeriod(days = 1)),
    sell = mapOf(USD to FixedDecimal.parse("391"), EUR to FixedDecimal.parse("431"), GEL to FixedDecimal.parse("148")),
)

/** The calculator on USD with the Ardshinbank sell rates; JPY has no bank quote and stays on the official rate. */
@Composable
private fun CalcBankPreview(keys: List<CalcKey>) {
    val expression = keys.fold(CalcExpression()) { acc, key -> acc.press(key) }
    val options = listOf(
        CalcSourceOptionUi(CalcRateSource.Cba, "ЦБ Армении", "официальный курс", checked = false),
        CalcSourceOptionUi(CalcRateSource.Bank(Bank.ARDSHINBANK), "Ардшинбанк", "безналичный · с сайта банка", checked = true),
        CalcSourceOptionUi(CalcRateSource.Bank(Bank.IDBANK), "IDBank", "карточный · rate.am", checked = false),
    )
    CurrencyCalculatorContent(
        buildCalculatorState(calcRates, expression, USD, today, ardshinQuotes, CalcRateSource.Bank(Bank.ARDSHINBANK), options),
        onBack = {}, onKey = {}, onSelect = {},
    )
}

/** `./gradlew :feature:currency:run --args="<dir>"` renders the currency screens in both themes to PNG. */
fun main(args: Array<String>) {
    val dir = File(args.getOrElse(0) { "build/currency-preview" }).apply { mkdirs() }
    val scale = 2f
    listOf(false to "light", true to "dark").forEach { (dark, theme) ->
        screens.forEach { (name, content) ->
            ImageComposeScene(width = (390 * scale).toInt(), height = (844 * scale).toInt(), density = Density(scale)) {
                MoneyTrackerTheme(darkTheme = dark) {
                    Box(Modifier.width(390.dp).height(844.dp).background(MoneyTrackerTheme.colors.surface)) { content() }
                }
            }.use { scene ->
                val bytes = scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                File(dir, "$name-$theme.png").writeBytes(bytes)
            }
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}
