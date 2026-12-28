package app.moneta.feature.currency.wide

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.BankRate
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BankRateRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.BankRefreshResult
import app.moneta.core.rates.HistoryResult
import app.moneta.core.rates.ManualRates
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.RefreshResult
import app.moneta.core.rates.TrackedCurrencies
import app.moneta.feature.currency.calculator.CurrencyCalculatorViewModel
import app.moneta.feature.currency.rates.CurrencyRatesViewModel
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

// Formatted amounts carry no-break and thin spaces and a word joiner.
private val spaces = Regex("[\\u00A0\\u2006\\u2060 ]+")

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2030, 5, 20)
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.NIL))
private val noon = object : Clock {
    override fun now(): Instant = Instant.parse("2030-05-20T08:00:00Z")
}

private fun rate(date: LocalDate, value: String, source: RateSource) =
    ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, date.toEpochDays())), date, USD, AMD, FixedDecimal.parse(value), source, meta)

/** The stored rates, one per day, written by the manual rates of the test. */
private class Rates(initial: List<ExchangeRate>) : ExchangeRateRepository, ManualRates {
    val all = MutableStateFlow(initial)

    override fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate): Flow<List<ExchangeRate>> =
        all.map { rates -> rates.filter { it.base == base && it.date in from..to }.sortedBy { it.date } }

    override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> =
        all.map { rates -> rates.filter { it.base == base && it.date <= date }.maxByOrNull { it.date } }

    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId = error("not used")
    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> = error("not used")
    override suspend fun delete(id: ExchangeRateId) = error("not used")

    override suspend fun set(currency: CurrencyCode, date: LocalDate, perUnit: FixedDecimal): ExchangeRateId {
        val written = rate(date, "1", RateSource.MANUAL).copy(rate = perUnit)
        all.value = all.value.filter { it.date != date } + written
        return written.id
    }

    override suspend fun clear(currency: CurrencyCode, date: LocalDate): HistoryResult? {
        all.value = all.value.filterNot { it.date == date && it.source == RateSource.MANUAL }
        return null
    }

    fun manual(): String? = all.value.firstOrNull { it.source == RateSource.MANUAL }?.rate?.toString()
}

private class Tracked(private val currencies: Set<CurrencyCode>) : TrackedCurrencies {
    override fun observe(): Flow<Set<CurrencyCode>> = flowOf(currencies)
}

private object NoRefresh : RatesRefresher {
    override suspend fun refresh(): RefreshResult = RefreshResult.UpToDate
    override suspend fun refreshIfStale(): RefreshResult = RefreshResult.UpToDate
}

private object NoBankRefresh : BankRatesRefresher {
    override suspend fun refresh(): BankRefreshResult = BankRefreshResult.NothingToTrack
    override suspend fun refreshIfStale(): BankRefreshResult = BankRefreshResult.NothingToTrack
}

private object NoBankRates : BankRateRepository {
    override suspend fun saveSnapshot(date: LocalDate, rates: List<BankRate>) = error("not used")
    override suspend fun snapshot(bank: Bank, date: LocalDate): List<BankRate> = emptyList()
    override suspend fun latestSnapshotDate(bank: Bank, from: LocalDate, to: LocalDate): LocalDate? = null
}

private object NoAccounts : AccountRepository {
    override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> = flowOf(emptyList())
    override fun observeAccount(id: AccountId): Flow<Account?> = error("not used")
    override fun observeBalances(asOf: LocalDate?): Flow<List<AccountBalance>> = error("not used")
    override suspend fun create(input: AccountInput, externalRef: ExternalRef?): AccountId = error("not used")
    override suspend fun update(id: AccountId, input: AccountInput) = error("not used")
    override suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?) = error("not used")
    override suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean) = error("not used")
    override suspend fun updatePlanning(id: AccountId, goal: AccountGoal?, loanPlan: LoanPlan?): Unit = error("not used")
    override suspend fun delete(id: AccountId) = error("not used")
    override suspend fun findByExternalRef(ref: ExternalRef): Account? = error("not used")
}

/** The section offscreen, 1440 wide, with what the shell gives it. */
@OptIn(InternalComposeUiApi::class)
private class Screen(rates: Rates, val undo: UndoHistory, currencies: Set<CurrencyCode> = setOf(USD)) : AutoCloseable {
    private var time = 0L
    private val life = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }.also { it.registry.currentState = Lifecycle.State.RESUMED }
    private val list = CurrencyRatesViewModel(Tracked(currencies), rates, NoRefresh, noon)
    private val calculator = CurrencyCalculatorViewModel(Tracked(currencies), rates, noon, NoAccounts, NoBankRates, NoBankRefresh)

    private val scene = ImageComposeScene(1440, 900, Density(1f), coroutineContext = Dispatchers.Unconfined) {
        CompositionLocalProvider(
            LocalLifecycleOwner provides life,
            LocalWindowLayout provides WindowLayout(1440.dp, 900.dp),
        ) {
            MonetaTheme(darkTheme = false) {
                CurrencyWideContent(
                    header = { MtSectionHeader("Валюты", actions = it) },
                    rates = list,
                    calculator = calculator,
                    cardModel = { remember(it) { CurrencyCardViewModel(it, rates, rates, undo, TodaySource { flowOf(today) }) } },
                    onRefresh = null,
                )
            }
        }
    }

    init {
        frames()
    }

    fun frames() = repeat(24) {
        time += 16_000_000L
        scene.render(time)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text.replace(spaces, " ") } +
            listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text)

    fun has(text: String): Boolean = nodes().any { text in it.strings() }

    fun click(text: String) {
        var node: SemanticsNode? = nodes().first { text in it.strings() }
        while (node != null && node.config.getOrNull(SemanticsActions.OnClick) == null) node = node.parent
        checkNotNull(node) { "«$text» is no button" }.config[SemanticsActions.OnClick].action?.invoke()
        frames()
    }

    fun type(field: String, text: String) {
        val node = nodes().first {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { name -> name.startsWith(field) } == true &&
                it.config.getOrNull(SemanticsActions.SetText) != null
        }
        node.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
        frames()
    }

    override fun close() = scene.close()
}

@OptIn(ExperimentalCoroutinesApi::class)
class CurrencySectionTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val cba = rate(today, "400", RateSource.CBA)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `WHEN an expression is typed EXPECT the other currency counted from its result`() {
        // Prepare
        val expected = true

        // Do
        val actual = Screen(Rates(listOf(cba)), UndoHistory()).use {
            it.type("Сумма", "2*3+1")
            // 7 USD at 400.
            it.has("2 800 ֏")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed text is not an expression EXPECT the error and the previous amount kept`() {
        // Prepare
        val expected = listOf(true, true)

        // Do
        val actual = Screen(Rates(listOf(cba)), UndoHistory()).use {
            it.type("Сумма", "7")
            it.type("Сумма", "7x")
            listOf(it.has("Не разобрать выражение"), it.has("2 800 ֏"))
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a manual rate is saved in the card and taken back EXPECT it written and then gone`() {
        // Prepare
        val rates = Rates(listOf(cba))
        val undo = UndoHistory()
        val expected = listOf("410", null)

        // Do
        val actual = Screen(rates, undo).use {
            it.click("1 $")
            it.type("Курс на", "410")
            it.click("Сохранить")
            val written = rates.manual()
            runBlocking { undo.undoLast() }
            listOf(written, rates.manual())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed date is not a date EXPECT the error and nothing written`() {
        // Prepare
        val rates = Rates(listOf(cba))
        val expected = listOf<Any?>(true, null)

        // Do
        val actual = Screen(rates, UndoHistory()).use {
            it.click("1 $")
            it.type("Дата", "31.02")
            it.type("Курс", "410")
            it.click("Сохранить")
            listOf(it.has("Не похоже на дату, например 24.12"), rates.manual())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no currency is tracked EXPECT the empty section`() {
        // Prepare
        val expected = true

        // Do
        val actual = Screen(Rates(emptyList()), UndoHistory(), currencies = emptySet()).use { it.has("Курсы не нужны") }

        // Check
        assertEquals(expected, actual)
    }
}
