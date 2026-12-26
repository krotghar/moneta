package app.moneta.feature.analytics.ui.wide

import androidx.compose.ui.input.key.Key
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.navigation.AnalyticsAgeOfMoneyRoute
import app.moneta.core.navigation.AnalyticsCapitalRoute
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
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
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.YearMonth
import org.koin.core.KoinApplication
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WideAnalyticsTest {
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
}

private val DAYS = Regex("""\d+ (день|дня|дней)""")
