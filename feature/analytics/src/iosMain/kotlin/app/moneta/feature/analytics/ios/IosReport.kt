package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.designsystem.ios.IosScreen
import org.koin.core.Koin

/** The reports; [title] — of the screen, [shortTitle] — where the system would cut a long one. */
enum class IosReportKind(val title: String, val shortTitle: String = title) {
    Summary("Аналитика"),
    Categories("Расходы по категориям", "Категории"),
    Category(""),
    Pace("Темп месяца", "Темп"),
    Envelope(""),
    Compare("Сравнение с обычным", "Сравнение"),
    IncomeExpense("Доходы и расходы", "Доходы"),
    PlanFact("План и факт"),
    Top("Крупнейшие операции", "Крупнейшие"),
    Payees("Получатели"),
    Payee(""),
    Why("Почему выросло", "Почему"),
    Trends("Тренды"),
    Capital("Капитал"),
    Reserve("Запас"),
    Age("Возраст денег", "Возраст"),
    Recurring("Повторяющиеся платежи", "Повторяющиеся"),
    Pattern(""),
    Calendar("Календарь расходов", "Календарь"),
    Day(""),
    Review("Итоги"),
}

/**
 * A step of the stack: a report, [id] — of what it is about, a UUID string, of a day — its date; [incomes] — of the incomes, not of the spending;
 * [base] — what [IosReportKind.Why] compares with; [tag] — the tag [IosReportKind.Category] is narrowed to.
 */
data class IosReport(val kind: IosReportKind, val id: String? = null, val incomes: Boolean = false, internal val base: ComparisonBase = ComparisonBase.AVERAGE_3, val tag: String? = null)

/** The two dates of a period of one's own, ISO, neither after [last]; [onPick] takes them back. */
class IosPeriodRequest(val from: String, val to: String, val last: String, val onPick: (from: String, to: String) -> Unit)

/** What the reports ask of the native shell. The ids are UUID strings. */
interface IosAnalyticsNavigator {
    fun openReport(report: IosReport)
    fun openOperation(id: String)
    fun newOperation()

    /** The form of a rule filled from the operation; [unit] — DAY, WEEK, MONTH or YEAR. */
    fun makeRegular(operationId: String, unit: String)
    fun openRule(id: String)

    fun choosePeriod(request: IosPeriodRequest)

    /** What the screen was about is hidden: back to the list. */
    fun close()
}

/** A report under the native scroll. */
abstract class IosReportScreen internal constructor() : IosScreen() {
    protected var title: String? = null
        set(value) {
            if (field == value || value == null) return
            field = value
            onTitle(value)
        }

    /** Set by the native side: the name of the category or the payee, once it is known. */
    var onTitle: (String) -> Unit = {}
        set(value) {
            field = value
            title?.let(value)
        }
}

fun iosReportScreen(koin: Koin, report: IosReport, navigator: IosAnalyticsNavigator): IosReportScreen = when (report.kind) {
    IosReportKind.Summary -> summaryPage(koin, navigator)
    IosReportKind.Categories -> categoriesPage(koin, navigator)
    IosReportKind.Category -> categoryPage(koin, requireNotNull(report.id), report.tag, navigator)
    IosReportKind.Pace -> pacePage(koin, navigator)
    IosReportKind.Envelope -> envelopePage(koin, requireNotNull(report.id), navigator)
    IosReportKind.Compare -> comparePage(koin, navigator)
    IosReportKind.IncomeExpense -> incomeExpensePage(koin, navigator)
    IosReportKind.PlanFact -> planFactPage(koin, navigator)
    IosReportKind.Top -> topPage(koin, navigator)
    IosReportKind.Payees -> payeesPage(koin, navigator)
    IosReportKind.Payee -> payeePage(koin, report.id, report.incomes, navigator)
    IosReportKind.Why -> whyPage(koin, requireNotNull(report.id), report.base, navigator)
    IosReportKind.Trends -> trendsPage(koin, navigator)
    IosReportKind.Capital -> capitalPage(koin, navigator)
    IosReportKind.Reserve -> reservePage(koin, navigator)
    IosReportKind.Age -> agePage(koin, navigator)
    IosReportKind.Recurring -> recurringPage(koin, navigator)
    IosReportKind.Pattern -> patternPage(koin, requireNotNull(report.id), navigator)
    IosReportKind.Calendar -> calendarPage(koin, navigator)
    IosReportKind.Day -> dayPage(koin, requireNotNull(report.id), navigator)
    IosReportKind.Review -> reviewPage(koin, navigator)
}
