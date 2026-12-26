package app.moneta.connector.analytics

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.connector.tool.readTool
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.report.COMPARE_THRESHOLD_UNITS
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.ageOfMoney
import app.moneta.core.analytics.report.capital
import app.moneta.core.analytics.report.categories
import app.moneta.core.analytics.report.category
import app.moneta.core.analytics.report.compare
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.analytics.report.pace
import app.moneta.core.analytics.report.payees
import app.moneta.core.analytics.report.periodReview
import app.moneta.core.analytics.report.recurring
import app.moneta.core.analytics.report.top
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs

/** Столько же месяцев, сколько на экране «Доходы и расходы»: от окна зависит средняя норма сбережений. */
private const val INCOME_EXPENSE_MONTHS = 24
private const val DEFAULT_TOP = 10
private const val MAX_TOP = 50

private val PERIOD = setOf("from", "to")

/** Отчёт и параметры, которые он понимает: лишний параметр — ошибка, а не молчаливо другой ответ. */
private enum class Report(val params: Set<String>) {
    PACE(PERIOD + "base"),
    CATEGORIES(PERIOD + "base" + "category"),
    COMPARE(PERIOD + "base"),
    INCOME_EXPENSE(PERIOD),
    REVIEW(PERIOD),
    PAYEES(PERIOD + "kind"),
    TOP(PERIOD + "kind" + "limit"),
    CAPITAL(PERIOD),
    AGE_OF_MONEY(emptySet()),
    SUBSCRIPTIONS(emptySet()),
}

private val OPTIONAL = listOf("from", "to", "base", "kind", "category", "limit")

internal val getReport = readTool(
    name = "get_report",
    title = "Отчёт",
    description = """
        Готовый отчёт аналитики, те же цифры, что в приложении, в основной валюте. Выбирай по вопросу:
        - pace — «укладываемся ли в этом месяце»: траты месяца на сегодня против прошлого месяца и остаток каждого конверта;
        - categories — «на что ушли деньги»: расходы по категориям; с category — одна категория по подкатегориям и месяцам;
        - compare — «почему потратили больше»: какие категории выросли и упали;
        - income_expense — «сколько зарабатываем и откладываем»: totals — за период, months — для хода по времени, до 24 месяцев, а не только период;
        - review — итоги месяца или года: главное, рекорды, самая крупная трата;
        - payees — кому платим или от кого получаем;
        - top — крупнейшие отдельные траты или доходы;
        - capital — сколько всего денег на дату to (from не нужен), с долгами и кредитами, и как менялось за год;
        - age_of_money — «возраст денег»: сколько дней деньги лежат до траты;
        - subscriptions — найденные повторяющиеся платежи и их цена в год.
        Период — from и to; без них текущий месяц, без to — по сегодня. Неоконченный период сравнивается с прошлым на то же число.
        Считаются только счета бюджета (в capital — все). Перевод из бюджета в накопления из конверта — трата в pace, categories, compare и top,
        а в payees он в строке без получателя; в income_expense и review он не трата, а moved_to_savings. Такой перевод без категории
        взят из «Свободно» и тратой нигде не считается, только moved_to_savings. Платёж по кредиту — не накопления, а обычный расход,
        без категории — «Без категории». Возвраты вычитаются из расходов.
        Взятое в долг и возвращённые вам долги входят в доходы, выданное в долг и отданное — в расходы.
        Если есть incomplete, части курсов нет и суммы неполные. Поиск и суммы по отдельным операциям — search_operations и summarize_operations.
    """.trimIndent(),
    input = {
        choice("report", Report.entries.map { it.name.lowercase() }, "Какой отчёт", required = true)
        date("from", "Начало периода; по умолчанию начало текущего месяца")
        date("to", "Конец периода; по умолчанию сегодня")
        choice("base", ComparisonBase.entries.map { it.name.lowercase() }, "С чем сравнить в pace, categories, compare: прошлый период (по умолчанию), среднее трёх прошлых, год назад (не для pace)")
        choice("kind", TopKind.entries.map { it.name.lowercase() }, "Для payees и top: расходы (по умолчанию) или доходы")
        text("category", "Для categories: категория верхнего уровня, имя или id из отчёта (архивная — только по id)")
        integer("limit", "Для top: сколько строк, по умолчанию $DEFAULT_TOP, до $MAX_TOP")
    },
) { args ->
    val report = Report.valueOf(args.requireChoice("report").uppercase())
    OPTIONAL.firstOrNull { args.has(it) && it !in report.params }?.let { extra ->
        val known = if (report.params.isEmpty()) "параметров у него нет" else "у него есть: ${report.params.joinToString()}"
        throw ToolError("Отчёт ${report.name.lowercase()} не понимает «$extra»; $known")
    }
    val period = period(args, today(), onDate = report == Report.CAPITAL)
    val book = when (val state = analytics.observeBook().first()) {
        AnalyticsState.NotConfigured -> throw ToolError("В приложении не выбрана основная валюта — отчётов пока нет")
        is AnalyticsState.Ready -> state.book
    }
    val names = reportNames()
    buildJsonObject {
        put("report", report.name.lowercase())
        when (report) {
            Report.PACE -> pace(book, period, args, names)
            Report.CATEGORIES -> args.text("category")?.let { category(book, period, args, names, topCategory(it)) } ?: categories(book, period, args, names)
            Report.COMPARE -> compare(book, period, args, names)
            Report.INCOME_EXPENSE -> incomeExpense(book, period)
            Report.REVIEW -> review(book, period, names)
            Report.PAYEES -> payees(book, period, args, names)
            Report.TOP -> top(book, period, args, names)
            Report.CAPITAL -> capital(book, period, names)
            Report.AGE_OF_MONEY -> ageOfMoney(book)
            Report.SUBSCRIPTIONS -> subscriptions(book, names)
        }
    }
}

/** Меньшие изменения `compare` и `periodReview` не показывают. */
private fun threshold(book: AnalyticsBook) = Money.ofDecimal(COMPARE_THRESHOLD_UNITS.toString(), book.mainCurrency)

private fun Args.base(): ComparisonBase = choice("base")?.let { ComparisonBase.valueOf(it.uppercase()) } ?: ComparisonBase.PREVIOUS

private fun Args.kind(): TopKind = choice("kind")?.let { TopKind.valueOf(it.uppercase()) } ?: TopKind.EXPENSES

private suspend fun ToolContext.topCategory(text: String) = lookup.category(text).orFail().also {
    if (it.parentId != null) throw ToolError("«${cleanText(it.name)}» — подкатегория: возьми категорию верхнего уровня или summarize_operations")
}.id

private fun JsonObjectBuilder.header(book: AnalyticsBook, period: AnalyticsPeriod, base: ComparisonBase? = null, baseAvailable: Boolean = false) {
    val clip = period.clip(book.today)
    put("period", clip.json())
    if (base != null) {
        if (baseAvailable) put("compared_with", clip.baseJson(base)) else put("compared_with", "сравнить не с чем: история короче")
    }
}

private fun JsonObjectBuilder.pace(book: AnalyticsBook, period: AnalyticsPeriod, args: Args, names: ReportNames) {
    if (period !is AnalyticsPeriod.Month) throw ToolError("Темп считается за один месяц: from — первое число, to — последнее или сегодня")
    val base = when (args.base()) {
        ComparisonBase.PREVIOUS -> PaceBase.PREVIOUS_MONTH
        ComparisonBase.AVERAGE_3 -> PaceBase.AVERAGE_3
        ComparisonBase.YEAR_AGO -> throw ToolError("Темп сравнивается только с previous или average_3")
    }
    val report = book.pace(period, base)
    put("month", report.month.toString())
    put("through", report.through.toString())
    put("month_passed_percent", percent(report.elapsedRatio))
    put("spent", money(report.spent))
    if (report.delta == null) put("compared_with", "сравнить не с чем: история короче")
    report.delta?.let {
        putJsonObject("compared_with") {
            report.baseDate?.let { date -> put("through", date.toString()) } ?: put("average_of", report.baseMonthsUsed)
            putDelta(it)
        }
    }
    put("spent_without_category", money(report.uncategorizedSpent))
    putIncomplete(book, EARLIEST..report.through)
    if (report.envelopes.isEmpty()) put("message", "За этот месяц конвертов нет: бюджет ещё не начат или пуст")
    val rows = report.envelopes.sortedByDescending { it.spent.amountMinor }.map { envelope ->
        buildJsonObject {
            put("category", names.category(envelope.categoryId))
            put("had", money(envelope.budget))
            put("spent", money(envelope.spent))
            put("left", money(envelope.budget - envelope.spent))
            envelope.spentRatio?.let { put("spent_percent", percent(it)) }
            put("status", envelope.status.name.lowercase())
            if (envelope.isWarning) put("warning", true)
        }
    }
    boundedList("envelopes", rows)
}

private fun JsonObjectBuilder.categories(book: AnalyticsBook, period: AnalyticsPeriod, args: Args, names: ReportNames) {
    val report = book.categories(period, args.base())
    header(book, period, args.base(), report.baseAvailable)
    put("total_amount", money(report.total))
    putDelta(report.totalDelta)
    putIncomplete(book, period.baseStart(args.base())..report.clip.through)
    val rows = report.rows.map { row ->
        buildJsonObject {
            putCategory(names, row.categoryId)
            put("amount", money(row.amount))
            put("share_percent", percent(row.share))
            put("operations", row.operationCount)
            putDelta(row.delta)
        }
    }
    boundedList("categories", rows)
}

private fun JsonObjectBuilder.category(
    book: AnalyticsBook,
    period: AnalyticsPeriod,
    args: Args,
    names: ReportNames,
    id: CategoryId,
) {
    val report = book.category(id, period, args.base())
    header(book, period, args.base(), report.delta != null)
    putCategory(names, id)
    put("total_amount", money(report.amount))
    putDelta(report.delta)
    report.shareOfAll?.let { put("share_percent", percent(it)) }
    put("operations", report.operationCount)
    report.average3?.let { put("average_of_3_months_before", money(it)) }
    putIncomplete(book, minOf(period.baseStart(args.base()), report.months.first().month.firstDay)..report.clip.through)
    putJsonArray("months") {
        report.months.filter { it.month <= book.today.yearMonth }.forEach {
            addJsonObject {
                put("month", it.month.toString())
                put("amount", money(it.amount))
            }
        }
    }
    val rows = report.subcategories.map { row ->
        buildJsonObject {
            put("category", if (row.isParentItself) "Без подкатегории" else names.category(row.categoryId))
            put("amount", money(row.amount))
            put("operations", row.operationCount)
            putDelta(row.delta)
        }
    }
    boundedList("subcategories", rows)
}

private fun JsonObjectBuilder.compare(book: AnalyticsBook, period: AnalyticsPeriod, args: Args, names: ReportNames) {
    val report = book.compare(period, args.base())
    header(book, period, args.base(), report.baseAvailable)
    put("total_amount", money(report.current))
    putDelta(report.delta)
    putIncomplete(book, period.baseStart(args.base())..report.clip.through)
    put("changes_from", money(threshold(book)))
    boundedList("changes", (report.increased + report.decreased).sortedByDescending { abs(it.delta.diff.amountMinor) }.map { it.json(names) })
}

private fun JsonObjectBuilder.incomeExpense(book: AnalyticsBook, period: AnalyticsPeriod) {
    val report = book.incomeExpense(period, INCOME_EXPENSE_MONTHS)
    header(book, period)
    put("totals", report.totals.json())
    putIncomplete(book, report.months.first().month.firstDay..report.clip.through)
    val first = report.firstMonth
    val months = report.months.filter { first != null && it.month >= first && it.month <= book.today.yearMonth }.asReversed()
    report.averageSavingsRate?.let { rate ->
        put("average_saved_percent", percent(rate))
        val full = months.filterNot { it.isPartial }
        putJsonObject("average_over") {
            put("from", full.last().month.toString())
            put("to", full.first().month.toString())
        }
    }
    boundedList("months", months.map { month ->
        JsonObject(buildJsonObject {
            put("month", month.month.toString())
            if (month.isPartial) put("through", month.through.toString())
        } + month.values.json())
    })
}

private fun JsonObjectBuilder.review(book: AnalyticsBook, period: AnalyticsPeriod, names: ReportNames) {
    if (period !is AnalyticsPeriod.Month && period !is AnalyticsPeriod.Year) {
        throw ToolError("Итоги бывают за месяц или за год: from и to — его начало и конец")
    }
    val report = book.periodReview(period)
    header(book, period, ComparisonBase.PREVIOUS, report.base != null)
    put("totals", report.totals.json())
    report.baseTotals?.let { put("totals_before", it.json()) }
    report.averageSavingsRate?.let { put("average_saved_percent", percent(it)) }
    if (report.averageSavingsRate != null) put("average_over_months", report.averageMonths)
    put("changes_from", money(threshold(book)))
    report.rising?.let { put("grew_most", it.json(names)) }
    report.falling?.let { put("fell_most", it.json(names)) }
    report.largest?.let {
        putJsonObject("largest_category") {
            put("category", names.category(it.categoryId))
            put("amount", money(it.amount))
            put("share_percent", percent(it.share))
        }
    }
    report.biggestExpense?.let { put("biggest_expense", it.json(names)) }
    val records = report.records
    records.maxDay?.let {
        putJsonObject("most_expensive_day") {
            put("date", it.date.toString())
            put("amount", money(it.amount))
        }
    }
    put("days", records.elapsedDays)
    put("days_without_spending", records.noSpendDays)
    records.maxMonth?.let { put("most_expensive_month", it.month.toString()) }
    records.minMonth?.let { put("cheapest_month", it.month.toString()) }
    records.bestSavingsMonth?.let { put("best_saving_month", it.month.toString()) }
    records.bestSavingsOfMonths?.let { put("best_saving_of_months", it) }
    putIncomplete(book, minOf(period.baseStart(ComparisonBase.PREVIOUS), period.lastMonth.minus(11, DateTimeUnit.MONTH).firstDay)..report.clip.through)
}

private fun JsonObjectBuilder.payees(book: AnalyticsBook, period: AnalyticsPeriod, args: Args, names: ReportNames) {
    val report = book.payees(period, args.kind())
    header(book, period, ComparisonBase.PREVIOUS, report.baseAvailable)
    put("kind", report.kind.name.lowercase())
    put("total_amount", money(report.total))
    put("operations", report.operationCount)
    put("operations_with_payee", report.operationsWithPayee)
    putIncomplete(book, period.baseStart(ComparisonBase.PREVIOUS)..report.clip.through)
    val rows = report.rows.map { row ->
        buildJsonObject {
            put("payee", names.payee(row.payeeId) ?: "Без получателя")
            put("amount", money(row.amount))
            put("operations", row.operationCount)
            row.averageTicket?.let { put("average", money(it)) }
            put("share_percent", percent(row.share))
            putDelta(row.delta)
        }
    }
    boundedList("payees", rows)
}

private fun JsonObjectBuilder.top(book: AnalyticsBook, period: AnalyticsPeriod, args: Args, names: ReportNames) {
    val limit = args.integer("limit") ?: DEFAULT_TOP
    if (limit !in 1..MAX_TOP) throw ToolError("limit — от 1 до $MAX_TOP")
    val report = book.top(period, args.kind(), limit = limit)
    header(book, period)
    put("kind", args.kind().name.lowercase())
    put("total_amount", money(report.total))
    put("shown_sum", money(report.topSum))
    putIncomplete(book, period.from..report.clip.through)
    boundedList("operations", report.rows.map { it.json(names) })
}

private fun JsonObjectBuilder.capital(book: AnalyticsBook, period: AnalyticsPeriod, names: ReportNames) {
    val report = book.capital(period)
    put("as_of", report.asOf.toString())
    put("total_amount", money(report.total))
    put("change_since_month_start", money(report.changeSinceMonthStart))
    put("change_over_12_months", money(report.changeOverWindow))
    put("budget_accounts", money(report.composition.budgetAccounts.amount))
    put("lent_minus_borrowed", money(report.composition.debts))
    putIncomplete(book, null, report.warnings)
    putJsonArray("months") {
        report.points.forEach {
            addJsonObject {
                put("date", it.date.toString())
                put("total", money(it.total))
            }
        }
    }
    val parts = report.composition.offBudget.map { it to false } + report.composition.loans.map { it to true }
    boundedList("other_accounts", parts.map { (part, loan) ->
        buildJsonObject {
            put("account", names.account(part.accountId))
            put("amount", money(part.amount))
            if (part.balance.currency != part.amount.currency) put("balance", money(part.balance))
            if (loan) put("loan", true)
        }
    })
}

private fun JsonObjectBuilder.ageOfMoney(book: AnalyticsBook) {
    val report = book.ageOfMoney()
    put("as_of", report.current.date.toString())
    put("days", report.current.days)
    if (report.current.days == null) put("message", "Пока мало трат, чтобы посчитать")
    report.changeMonth?.let { put("change_over_month", it) }
    putIncomplete(book, EARLIEST..book.today, report.warnings)
    putJsonArray("months") {
        report.points.filter { it.days != null }.forEach {
            addJsonObject {
                put("date", it.date.toString())
                put("days", it.days)
            }
        }
    }
}

private fun JsonObjectBuilder.subscriptions(book: AnalyticsBook, names: ReportNames) {
    val report = book.recurring()
    fun annual(list: List<RecurringPattern>) = money(Money(list.sumOf { it.annualCost?.amountMinor ?: 0L }, book.mainCurrency))
    val notRegular = report.patterns.filterNot { it.isRegular }
    put("count", report.patterns.size)
    put("annual_cost", annual(report.patterns))
    put("not_in_recurring", notRegular.size)
    put("not_in_recurring_annual_cost", annual(notRegular))
    if (report.hidden.isNotEmpty()) put("hidden_by_user", report.hidden.size)
    report.historyStart?.let { put("history_since", it.toString()) }
    val noRate = report.patterns.filter { it.annualCost == null }.map { it.typicalAmount.currency.value }.distinct()
    if (noRate.isNotEmpty()) put("annual_cost_incomplete", "нет курса ${noRate.joinToString()}: эти платежи не вошли в annual_cost")
    putIncomplete(book, EARLIEST..book.today)
    boundedList("subscriptions", report.patterns.map { pattern ->
        buildJsonObject {
            put("category", names.category(pattern.categoryId))
            pattern.comment?.let { put("comment", cleanText(it)) }
            names.payee(pattern.payeeId)?.let { put("payee", it) }
            put("account", names.account(pattern.accountId))
            put("every", pattern.period.name.lowercase())
            put("amount", money(pattern.typicalAmount))
            if (pattern.amountVaries) put("amount_varies", true)
            put("annual_cost", pattern.annualCost?.let(::money))
            pattern.priceChange?.let {
                putJsonObject("price_change") {
                    put("before", money(it.previous))
                    put("now", money(it.current))
                    put("since", it.since.toString())
                }
            }
            put("last_date", pattern.lastDate.toString())
            put("in_recurring", pattern.isRegular)
            pattern.ruleId?.let { put("recurring_id", it.value.toString()) }
        }
    })
}
