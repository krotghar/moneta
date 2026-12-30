package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.analytics.report.recurring
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.ui.RecurringGroup
import app.moneta.feature.analytics.ui.dayText
import app.moneta.feature.analytics.ui.group
import app.moneta.feature.analytics.ui.patternTitle
import app.moneta.feature.analytics.ui.recurrenceAmountText
import app.moneta.feature.analytics.ui.recurrenceDetailText
import app.moneta.feature.analytics.ui.signedPercentText
import org.koin.core.Koin

/** Two patterns may have one key: the first payment tells them apart. */
private val RecurringPattern.id: String get() = occurrences.first().operationId.value.toString()

private val groups = listOf(RecurringGroup.PriceUp to "Подорожали", RecurringGroup.Regular to "Заведены", RecurringGroup.NotRegular to "Не заведены")

private fun IosAnalyticsNavigator.makeRegular(pattern: RecurringPattern) =
    makeRegular(pattern.occurrences.maxBy { it.date }.operationId.value.toString(), pattern.prefill.rule.unit.name)

/** «каждую неделю · ≈ 2 600 ֏»: the sign stays with its number. */
private fun payment(pattern: RecurringPattern) = recurrenceAmountText(pattern).replace("≈ ", "≈\u00A0")

internal fun recurringPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, _, _ -> book.recurring() }, periods = false,
) { data, _, page ->
    val report = data.report
    if (report.patterns.isEmpty()) {
        +ReportItem.Empty("none", "event_repeat", "Повторов пока не видно")
    } else {
        val main = data.book.mainCurrency
        fun yearly(list: List<RecurringPattern>) = Money(list.sumOf { it.annualCost?.amountMinor ?: 0L }, main)
        val loose = report.patterns.filterNot { it.isRegular }
        +ReportItem.Hero(
            "Повторяющиеся платежи, в год",
            nearAmount(yearly(report.patterns)),
            if (loose.isEmpty()) emptyList() else listOf("из них не заведены ${nearAmount(yearly(loose))}"),
        )
    }
    groups.forEach { (group, title) ->
        val patterns = report.patterns.filter { it.group() == group }
        if (patterns.isEmpty()) return@forEach
        header("group-$group", title)
        rows(patterns.map { patternRow(it, data.refs, navigator) })
    }
    if (report.hidden.isNotEmpty()) {
        header("hidden", "Скрытые")
        rows(
            report.hidden.map { pattern ->
                RowUi(
                    key = "hidden-${pattern.id}",
                    title = patternTitle(pattern, data.refs),
                    subtitle = payment(pattern),
                    sign = data.refs.sign(pattern.categoryId),
                    button = ButtonUi("Вернуть") { page.unhidePattern(pattern.key) },
                )
            },
        )
    }
}

private fun patternRow(pattern: RecurringPattern, refs: AnalyticsRefs, navigator: IosAnalyticsNavigator): RowUi {
    val change = pattern.priceChange
    val row = RowUi(
        key = "pattern-${pattern.id}",
        title = patternTitle(pattern, refs),
        subtitle = payment(pattern),
        amount = pattern.annualCost?.let { nearAmount(it) } ?: "—",
        second = "в год",
        sign = refs.sign(pattern.categoryId),
        chevron = true,
        onClick = { navigator.openReport(IosReport(IosReportKind.Pattern, pattern.id)) },
    )
    return when {
        change != null -> row.copy(amount = formatAmount(change.current, AmountSign.None), second = "было ${formatAmount(change.previous, AmountSign.None)}")
        pattern.isRegular -> row
        else -> row.copy(
            subtitle = "${payment(pattern)}\n${pattern.annualCost?.let { "${nearAmount(it)} в год" }.orEmpty()}".trim(),
            amount = null, second = null, chevron = false, button = ButtonUi("Завести") { navigator.makeRegular(pattern) },
        )
    }
}

/** What is known of a repeating payment, with its payments; hiding it goes back to the list. */
internal fun patternPage(koin: Koin, id: String, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, _, _ -> book.recurring().patterns.firstOrNull { it.id == id } }, periods = false,
    title = { data -> data.report?.let { patternTitle(it, data.refs).substringAfterLast(" / ").replaceFirstChar(Char::uppercase) } ?: "\u00A0" },
) { data, _, page ->
    val pattern = data.report
    if (pattern == null) {
        +ReportItem.Empty("none", "event_repeat", "Повторов пока не видно")
        return@ReportPage
    }
    val refs = data.refs
    val now = formatAmount(pattern.lastAmount, AmountSign.None)
    +ReportItem.Hero(
        "${refs.categoryPathName(pattern.categoryId)} · ${recurrenceDetailText(pattern)}",
        now,
        listOfNotNull(
            pattern.annualCost?.let { "${nearAmount(it)} в год" },
            pattern.priceChange?.let { "было ${formatAmount(it.previous, AmountSign.None)}, ${signedPercentText(it.ratio)}" },
        ),
    )
    val rule = pattern.ruleId
    rows(
        listOfNotNull(
            if (rule != null) {
                RowUi("rule", "Правило", chevron = true, onClick = { navigator.openRule(rule.value.toString()) })
            } else {
                RowUi("make", "Сделать регулярной", titleTone = RowTone.Picked, onClick = { navigator.makeRegular(pattern) }).takeIf { !pattern.isRegular }
            },
            RowUi("hide", "Не повторяется", titleTone = RowTone.Alarm, onClick = {
                page.hidePattern(pattern.key)
                navigator.close()
            }),
        ),
    )
    header("payments", "Платежи")
    rows(
        pattern.occurrences.sortedByDescending { it.date }.map { payment ->
            RowUi(
                key = "op-${payment.operationId.value}",
                title = dayText(payment.date, data.today),
                amount = formatAmount(payment.amount, AmountSign.Minus),
                onClick = { navigator.openOperation(payment.operationId.value.toString()) },
            )
        },
    )
}
