package app.moneta.feature.analytics.ui.wide

import androidx.compose.ui.input.key.Key
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.navigation.AnalyticsAgeOfMoneyRoute
import app.moneta.core.navigation.AnalyticsCapitalRoute
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsOpsRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsPayeesRoute
import app.moneta.core.navigation.AnalyticsRecurringRoute
import app.moneta.core.navigation.AnalyticsReserveRoute
import app.moneta.core.navigation.AnalyticsTopRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.preview.PreviewHistory
import app.moneta.feature.analytics.preview.previewKoin
import app.moneta.feature.analytics.preview.seedPreviewData
import app.moneta.feature.analytics.state.AnalyticsSession
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.junit.Rule
import org.koin.core.KoinApplication
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WideAnalyticsTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stages = mutableListOf<AnalyticsStage>()
    private var app: KoinApplication? = null

    private fun seeded(history: PreviewHistory = PreviewHistory.Full): KoinApplication =
        app ?: previewKoin().also { app = it; runBlocking { seedPreviewData(it.koin, history) } }

    private fun show(width: Int = 1440, history: PreviewHistory = PreviewHistory.Full, route: Route? = null, height: Int = 1000): AnalyticsStage {
        val koin = seeded(history)
        val stage = if (route == null) AnalyticsStage(koin, width, height) else AnalyticsStage(koin, width, height, route)
        return stage.also { stages += it }
    }

    @AfterTest
    fun tearDown() {
        stages.forEach { it.close() }
        app?.close()
    }

    private fun AnalyticsStage.openMore(report: WideReport) {
        awaitText("Ещё отчёты")
        click("Ещё отчёты")
        awaitText(WideReport.AgeOfMoney.title)
        click(report.title, last = true)
    }

    /** What the phone's screen of [route] says in money is said by the wide [report] too. */
    private fun amountsMissing(route: Route, report: WideReport): Set<String> {
        val phone = show(390, route = route, height = 6000)
        phone.await("phone amounts") { phone.amounts().size > 1 }
        val wide = show(1920, height = 3000)
        wide.awaitText("Куда ушло")
        if (report.isTab) wide.click(report.title) else wide.openMore(report)
        wide.await("no ${report.title}") { report == WideReport.Overview || !wide.has("Куда ушло") }
        wide.await("wide amounts") { wide.amounts().isNotEmpty() }
        return phone.amounts() - wide.amounts()
    }

    @Test
    fun `WHEN categories are shown on both layouts EXPECT same amounts`() = assertEquals(
        emptySet(),
        show(390, route = AnalyticsCategoriesRoute, height = 6000).let { phone ->
            phone.await("rows") { phone.has("Другое") }
            // The base of the phone screen is another one, so only the amounts of the rows are compared.
            val wide = show(1920, height = 3000)
            wide.awaitText("Куда ушло")
            listOf("260 687", "34 812", "32 734", "20 000", "15 000", "9 228", "7 348", "7 233", "387 917")
                .filterNot { phone.has(it) && wide.has(it) }.toSet()
        },
    )

    @Test
    fun `WHEN pace is compared with a year ago on both layouts EXPECT same difference`() {
        // Prepare
        val phone = show(390, route = AnalyticsPaceRoute())
        phone.awaitText("Год назад")
        phone.click("Год назад")
        phone.awaitText("чем к 18 ноября 2025")
        val expected = phone.texts().first { "чем к 18 ноября 2025" in it }
        val wide = show()
        wide.awaitText("Год назад")

        // Do
        wide.click("Год назад")
        wide.awaitText("чем к 18 ноября 2025")
        val actual = wide.texts().first { "чем к 18 ноября 2025" in it }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees are shown on both layouts EXPECT same amounts`() =
        assertEquals(emptySet(), amountsMissing(AnalyticsPayeesRoute, WideReport.Payees))

    @Test
    fun `WHEN capital is shown on both layouts EXPECT same amounts`() =
        // The dollars of the deposit stand next to its name on the phone only.
        assertEquals(setOf("11500"), amountsMissing(AnalyticsCapitalRoute, WideReport.Capital))

    @Test
    fun `WHEN comparison is shown on both layouts EXPECT same amounts`() =
        assertEquals(emptySet(), amountsMissing(AnalyticsCompareRoute, WideReport.Compare))

    @Test
    fun `WHEN subscriptions are shown on both layouts EXPECT same amounts`() =
        // The phone also says the sum of both groups and by how much the rent rose; here it is a percent.
        assertEquals(setOf("3649174", "10000"), amountsMissing(AnalyticsRecurringRoute, WideReport.Recurring))

    @Test
    fun `WHEN reserve is shown on both layouts EXPECT same amounts`() =
        assertEquals(emptySet(), amountsMissing(AnalyticsReserveRoute, WideReport.Reserve))

    @Test
    fun `WHEN biggest operations are shown on both layouts EXPECT the ten of the phone among the twenty`() =
        // The sum of ten is another than the sum of twenty.
        assertEquals(1, amountsMissing(AnalyticsTopRoute, WideReport.Top).size)

    @Test
    fun `WHEN age of money is shown on both layouts EXPECT same days`() {
        // Prepare
        val phone = show(390, route = AnalyticsAgeOfMoneyRoute)
        phone.await("days") { phone.texts().any { DAYS.matches(it) } }
        val expected = phone.texts().first { DAYS.matches(it) }
        val wide = show()

        // Do
        wide.openMore(WideReport.AgeOfMoney)
        wide.await("days") { wide.texts().any { DAYS.matches(it) } }
        val actual = wide.texts().first { DAYS.matches(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is clicked EXPECT its operations in the card and the report in place`() {
        // Prepare
        val stage = show()
        stage.awaitText("Куда ушло")

        // Do
        stage.click("Кафе")
        stage.awaitText("8 операций в ноябре")
        val actual = Triple(stage.has("−32 734"), stage.has("Куда ушло"), stage.opened.toList())

        // Check
        assertEquals(Triple(true, true, emptyList()), actual)
    }

    @Test
    fun `WHEN payee is clicked EXPECT its operations in the card`() {
        // Prepare
        val stage = show()
        stage.awaitText("Получатели")
        stage.click("Получатели")
        stage.awaitText("Yandex Go")

        // Do
        stage.click("Yandex Go")
        stage.awaitText("3 операции в ноябре")

        // Check
        assertTrue(stage.has("−7 233"))
    }

    @Test
    fun `WHEN day is clicked EXPECT its operations in the card`() {
        // Prepare
        val stage = show()
        stage.awaitText("Календарь")
        stage.click("Календарь")
        stage.awaitText("263 163")

        // Do
        stage.click("263 163")

        // Check
        stage.awaitText("10 ноября, вторник")
        stage.awaitText("−263 163")
    }

    @Test
    fun `WHEN operation of the card is clicked without a form EXPECT its screen opened`() {
        // Prepare
        val stage = show()
        stage.awaitText("Куда ушло")
        stage.click("Кафе")
        stage.awaitText("Лаваш")

        // Do
        stage.click("Лаваш")

        // Check
        assertTrue(stage.opened.single() is OperationEditorRoute)
    }

    @Test
    fun `WHEN brackets are pressed EXPECT month and with Shift report changed`() {
        // Prepare
        val stage = show()
        stage.awaitText("Ноябрь 2026")

        // Do
        stage.press(Key.LeftBracket)
        stage.awaitText("Октябрь 2026")
        stage.press(Key.RightBracket)
        stage.awaitText("Ноябрь 2026")
        stage.press(Key.RightBracket, shift = true)

        // Check
        stage.awaitText("Цветом отмечены месяцы дороже обычного")
    }

    @Test
    fun `WHEN report does not depend on month EXPECT brackets leave the month alone`() {
        // Prepare
        val stage = show()
        stage.awaitText("Капитал")
        stage.click("Капитал")
        stage.awaitText("Из чего")

        // Do
        stage.press(Key.LeftBracket)
        stage.click("Обзор")

        // Check
        stage.awaitText("Ноябрь 2026")
    }

    @Test
    fun `WHEN arrow is pressed after a click on a payee EXPECT the next one in the card`() {
        // Prepare
        val stage = show()
        stage.awaitText("Получатели")
        stage.click("Получатели")
        stage.awaitText("Yandex Go")
        stage.click("Yandex Go")
        stage.awaitText("3 операции в ноябре")

        // Do
        stage.press(Key.DirectionDown)

        // Check
        stage.awaitText("1 операция в ноябре")
    }

    @Test
    fun `WHEN arrow is pressed after a click on a cell EXPECT the month next to it in the card`() {
        // Prepare
        val stage = show()
        stage.awaitText("Категории")
        stage.click("Категории")
        stage.awaitText("12 860")
        stage.click("12 860")
        stage.awaitText("3 операции в октябре")

        // Do
        stage.press(Key.DirectionRight)

        // Check
        stage.awaitText("в ноябре")
        assertTrue(stage.has("−12 637"))
    }

    @Test
    fun `WHEN arrow is pressed before any click EXPECT the first row in the card`() {
        // Prepare
        val stage = show()
        stage.awaitText("Получатели")
        stage.click("Получатели")
        stage.awaitText("Ереван Сити")

        // Do
        stage.press(Key.DirectionDown)

        // Check
        stage.awaitText("4 операции в ноябре")
    }

    @Test
    fun `WHEN month of the table is clicked EXPECT it chosen and the table not moved`() {
        // Prepare
        val stage = show()
        stage.awaitText("Доходы и расходы")
        stage.click("Доходы и расходы")
        stage.awaitText("Июль 2026")

        // Do
        stage.click("Июль 2026")
        stage.await("period") { stage.texts().count { it == "Июль 2026" } > 1 }

        // Check
        assertTrue(stage.has("Ноябрь 2026, по 18-е"))
    }

    @Test
    fun `WHEN there are no operations EXPECT what to do first`() {
        // Prepare
        val stage = show(history = PreviewHistory.Empty)
        stage.awaitText("Пока нечего показать")

        // Do
        stage.click("Новая операция")

        // Check
        assertEquals<List<Route>>(listOf(OperationEditorRoute()), stage.opened.toList())
    }

    @Test
    fun `WHEN chosen period is a year EXPECT review of the year`() {
        // Prepare
        seeded().koin.get<AnalyticsSession>().setPeriod(AnalyticsPeriod.Year(2026))
        val stage = show()

        // Do
        stage.openMore(WideReport.Review)

        // Check
        stage.awaitText("Итоги 2026 года")
        assertEquals(YearMonth(2026, 11), windowEnd(YearMonth(2026, 12), YearMonth(2026, 11), 6))
    }

    @Test
    fun `WHEN chosen quarter is not over EXPECT the current month in overview and calendar`() {
        // Prepare
        seeded().koin.get<AnalyticsSession>().setPeriod(AnalyticsPeriod.Quarter(2026, 4))
        val stage = show()

        // Do
        stage.awaitText("Из конвертов за ноябрь")
        stage.click("Календарь")

        // Check
        stage.awaitText("Дней без трат: 2 из 18")
        assertTrue(stage.has("Ноябрь 2026"))
    }

    @Test
    fun `WHEN another month and then the month of the tab are picked in the card EXPECT the card follows the tab again`() {
        // Prepare
        val stage = show()
        stage.awaitText("Куда ушло")
        stage.click("Кафе")
        stage.awaitText("8 операций в ноябре")
        stage.click("Октябрь: 29 138 ֏")
        stage.awaitText("в октябре")
        stage.click("Ноябрь: 32 734 ֏")
        stage.awaitText("8 операций в ноябре")

        // Do
        stage.press(Key.LeftBracket)

        // Check
        stage.awaitText("в октябре")
    }

    @Test
    fun `WHEN two subscriptions have one key EXPECT two rows and the card of the clicked one`() {
        // Prepare
        val app = seeded(PreviewHistory.Empty)
        runBlocking {
            val card = app.koin.get<AccountRepository>().observeAccounts().first().first { it.name == "Карта Ameria" }.id
            val category = app.koin.get<CategoryRepository>().observeCategories().first().first { it.name == "Подписки" }.id
            listOf(9, 10, 11).forEach { month ->
                listOf(99_000L, 300_000L).forEach { amount ->
                    app.koin.get<OperationRepository>().create(
                        OperationInput(LocalDate(2026, month, 5), OperationDetails.Expense(card, amount, category, null), null, emptySet()),
                    )
                }
            }
        }
        val stage = show()
        stage.openMore(WideReport.Recurring)
        stage.awaitText("3 000 ֏")

        // Do
        stage.click("990 ֏")

        // Check
        stage.awaitText("−990 ֏")
        assertTrue(!stage.has("−3 000 ֏"))
    }

    @Test
    fun `WHEN subscription is hidden and taken back EXPECT it in the list again`() {
        // Prepare
        val undo = UndoHistory()
        seeded().koin.loadModules(listOf(module { single { undo } }))
        val stage = show()
        stage.openMore(WideReport.Recurring)
        stage.awaitText("Кофейни / Кофейня на Абовяна")
        val before = stage.has("Скрытые")

        // Do
        stage.click("Скрыть")
        stage.awaitText("Скрытые")
        stage.await("undo step") { undo.notice.value != null }
        runBlocking { undo.undoLast() }
        stage.await("nothing hidden") { !stage.has("Скрытые") }

        // Check
        assertEquals(false, before)
    }

    @Test
    fun `WHEN Esc is pressed EXPECT the card closed and the report in place`() {
        // Prepare
        val stage = show()
        stage.awaitText("Куда ушло")
        stage.click("Кафе")
        stage.awaitText("8 операций в ноябре")

        // Do
        stage.back()

        // Check
        stage.await("closed card") { !stage.has("8 операций в ноябре") }
        assertTrue(stage.has("Куда ушло"))
    }

    @Test
    fun `WHEN there are balances but no operations EXPECT capital shown`() {
        // Prepare
        val stage = show(history = PreviewHistory.Empty)
        stage.awaitText("Пока нечего показать")

        // Do
        stage.click("Капитал")

        // Check
        stage.awaitText("Срочный вклад")
    }

    @Test
    fun `WHEN route of one day is opened on a wide window EXPECT the calendar and the card of the day`() {
        // Prepare
        val route = AnalyticsOpsRoute(date = "2026-11-10")

        // Do
        val stage = show(route = route)

        // Check
        stage.awaitText("Дней без трат")
        stage.awaitText("10 ноября, вторник")
    }

    @Test
    fun `WHEN route of a report is opened on a wide window EXPECT the wide report`() {
        // Prepare
        val route = AnalyticsCapitalRoute

        // Do
        val stage = show(route = route)

        // Check
        stage.awaitText("Из чего")
        assertTrue(stage.has("Ещё отчёты"))
    }
}

private val DAYS = Regex("""\d+ (день|дня|дней)""")
