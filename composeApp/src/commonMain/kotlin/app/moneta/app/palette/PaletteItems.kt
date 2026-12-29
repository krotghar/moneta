package app.moneta.app.palette

import app.moneta.app.more.MoreTab
import app.moneta.core.navigation.AnalyticsAgeOfMoneyRoute
import app.moneta.core.navigation.AnalyticsCalendarRoute
import app.moneta.core.navigation.AnalyticsCapitalRoute
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsPayeesRoute
import app.moneta.core.navigation.AnalyticsPlanFactRoute
import app.moneta.core.navigation.AnalyticsRecurringRoute
import app.moneta.core.navigation.AnalyticsReserveRoute
import app.moneta.core.navigation.AnalyticsReviewRoute
import app.moneta.core.navigation.AnalyticsTopRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.core.navigation.Route
import app.moneta.core.navigation.UncategorizedRoute

// The sections of the shell, in the order of its tabs.
internal const val OPERATIONS_SECTION = 0
internal const val ACCOUNTS_SECTION = 1
internal const val BUDGET_SECTION = 2
internal const val ANALYTICS_SECTION = 3

/** Where a line of the quick jump leads. */
internal sealed interface PaletteTarget {
    data object NewOperation : PaletteTarget
    data object Theme : PaletteTarget
    data object Help : PaletteTarget
    data object Report : PaletteTarget

    /** The root of a section. */
    data class Root(val section: Int) : PaletteTarget
    data class Open(val section: Int, val route: Route) : PaletteTarget
    data class More(val tab: MoreTab) : PaletteTarget

    /** An account of the side panel, which knows its own click. */
    class Account(val open: () -> Unit) : PaletteTarget
}

internal data class PaletteItem(
    val title: String,
    val icon: String,
    val target: PaletteTarget,
    val trailing: String? = null,
    val negative: Boolean = false,
    /** What else the search looks at. */
    val keywords: String = "",
)

internal data class PaletteGroup(val title: String, val items: List<PaletteItem>)

internal data class PaletteAccount(val name: String, val amount: String, val negative: Boolean, val open: () -> Unit)

/** An envelope of the current month, [route] leads to it. */
internal data class PaletteEnvelope(val name: String, val available: String, val negative: Boolean, val route: Route, val group: String = "")

private fun report(name: String, route: Route) =
    PaletteItem("$name: отчёт", "bar_chart", PaletteTarget.Open(ANALYTICS_SECTION, route))

private val sections = listOf(
    PaletteItem("Счета", "account_balance_wallet", PaletteTarget.Root(ACCOUNTS_SECTION)),
    PaletteItem("Обзор", "bar_chart", PaletteTarget.Root(ANALYTICS_SECTION), keywords = "аналитика, отчёты"),
    report("Темп месяца", AnalyticsPaceRoute()),
    report("Доходы и расходы", AnalyticsIncomeExpenseRoute),
    report("Расходы по категориям", AnalyticsCategoriesRoute),
    report("Тренды", AnalyticsTrendsRoute),
    report("Сравнение с обычным", AnalyticsCompareRoute),
    report("Капитал", AnalyticsCapitalRoute),
    report("Бюджет: план и факт", AnalyticsPlanFactRoute),
    report("Запас", AnalyticsReserveRoute),
    report("Возраст денег", AnalyticsAgeOfMoneyRoute),
    report("Крупнейшие операции", AnalyticsTopRoute),
    report("Получатели", AnalyticsPayeesRoute),
    report("Календарь расходов", AnalyticsCalendarRoute),
    report("Повторяющиеся платежи", AnalyticsRecurringRoute),
    report("Итоги", AnalyticsReviewRoute()),
    PaletteItem("Категории и метки", "category", PaletteTarget.More(MoreTab.Categories), keywords = "метки"),
    PaletteItem("Регулярные платежи", "event_repeat", PaletteTarget.More(MoreTab.Recurring), keywords = "повтор, подписка"),
    PaletteItem("Получатели", "storefront", PaletteTarget.More(MoreTab.Payees)),
    PaletteItem("Курсы валют", "currency_exchange", PaletteTarget.More(MoreTab.Currencies), keywords = "курс, калькулятор"),
    PaletteItem("Настройки", "settings", PaletteTarget.More(MoreTab.Settings)),
    PaletteItem("Сверить с выпиской", "fact_check", PaletteTarget.Open(ACCOUNTS_SECTION, ReconcileRoute())),
)

/**
 * The lines of the quick jump in their order; a block with nothing in it is left out. No envelopes before the budget is
 * started. [report] — there is a form for problems.
 */
internal fun paletteGroups(
    uncategorized: Int,
    accounts: List<PaletteAccount>,
    envelopes: List<PaletteEnvelope>,
    report: Boolean = false,
): List<PaletteGroup> {
    val actions = listOfNotNull(
        PaletteItem("Новая операция", "add", PaletteTarget.NewOperation, trailing = "N"),
        PaletteItem(
            "Разобрать операции без категории",
            "help",
            PaletteTarget.Open(OPERATIONS_SECTION, UncategorizedRoute),
            trailing = uncategorized.takeIf { it > 0 }?.toString(),
        ),
        PaletteItem("Распределить деньги", "move_to_inbox", PaletteTarget.Root(BUDGET_SECTION), keywords = "бюджет, конверты"),
        PaletteItem("Светлая или тёмная тема", "contrast", PaletteTarget.Theme),
        PaletteItem("Сообщить о проблеме", "bug_report", PaletteTarget.Report, keywords = "проблема, ошибка, баг, отчёт, не работает").takeIf { report },
        PaletteItem("Сочетания клавиш", "keyboard", PaletteTarget.Help, trailing = "?"),
    )
    val accountItems = accounts.map {
        PaletteItem(it.name, "account_balance_wallet", PaletteTarget.Account(it.open), trailing = it.amount, negative = it.negative, keywords = "счёт")
    }
    val envelopeItems = envelopes.map {
        PaletteItem(
            it.name,
            "donut_large",
            PaletteTarget.Open(BUDGET_SECTION, it.route),
            trailing = it.available,
            negative = it.negative,
            keywords = "конверт ${it.group}".trim(),
        )
    }
    return listOf(
        PaletteGroup("Действия", actions),
        PaletteGroup("Разделы", sections),
        PaletteGroup("Счета", accountItems),
        PaletteGroup("Конверты", envelopeItems),
    ).filter { it.items.isNotEmpty() }
}
