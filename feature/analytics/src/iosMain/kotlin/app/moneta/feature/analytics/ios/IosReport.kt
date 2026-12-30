package app.moneta.feature.analytics.ios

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
}

/** A step of the stack: a report, [id] — of what it is about, a UUID string; [incomes] — of the incomes, not of the spending. */
data class IosReport(val kind: IosReportKind, val id: String? = null, val incomes: Boolean = false)

/** What the reports ask of the native shell. The ids are UUID strings. */
interface IosAnalyticsNavigator {
    fun openReport(report: IosReport)
    fun openOperation(id: String)
    fun newOperation()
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
    IosReportKind.Category -> categoryPage(koin, requireNotNull(report.id), navigator)
    IosReportKind.Pace -> pacePage(koin, navigator)
    IosReportKind.Envelope -> envelopePage(koin, requireNotNull(report.id), navigator)
    IosReportKind.Compare -> comparePage(koin, navigator)
    IosReportKind.IncomeExpense -> incomeExpensePage(koin, navigator)
    IosReportKind.PlanFact -> planFactPage(koin, navigator)
    IosReportKind.Top -> topPage(koin, navigator)
    IosReportKind.Payees -> payeesPage(koin, navigator)
    IosReportKind.Payee -> payeePage(koin, report.id, report.incomes, navigator)
}
