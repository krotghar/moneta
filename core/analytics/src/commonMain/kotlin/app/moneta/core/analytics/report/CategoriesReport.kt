package app.moneta.core.analytics.report

import app.moneta.core.analytics.merge
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.plusMonths
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.yearMonth

/** Rows: top-level categories with a non-zero net in the period or in the base, biggest first; the ones that fell to zero come last. */
data class CategoriesReport(
    val clip: PeriodClip,
    val base: ComparisonBase,
    val baseAvailable: Boolean,
    val total: Money,
    val baseTotal: Money?,
    val totalDelta: Delta?,
    val rows: List<CategoryShare>,
)

data class CategoryShare(
    val categoryId: CategoryId,
    val amount: Money,
    /** amount / total; 0 when the total is not positive. */
    val share: Double,
    val operationCount: Int,
    val delta: Delta?,
)

fun AnalyticsBook.categories(
    period: AnalyticsPeriod,
    base: ComparisonBase = ComparisonBase.PREVIOUS,
    tagId: TagId? = null,
): CategoriesReport {
    val clip = period.clip(today)
    val current = periodSpend(period, tagId)
    val baseSpend = baseSpend(period, base, tagId)
    val counts = operationCounts(period, tagId)
    val total = current.values.sum()
    val ids = (current.keys + baseSpend?.byTop?.keys.orEmpty()).filter {
        (current[it] ?: 0L) != 0L || (baseSpend?.byTop?.get(it) ?: 0L) != 0L
    }
    val rows = ids.map { id ->
        val amount = current[id] ?: 0L
        CategoryShare(
            categoryId = id,
            amount = money(amount),
            share = if (total > 0) amount.toDouble() / total else 0.0,
            operationCount = counts[id] ?: 0,
            delta = baseSpend?.let { delta(it.byTop[id] ?: 0L, amount) },
        )
    }
    val (present, gone) = rows.partition { it.amount.amountMinor != 0L }
    return CategoriesReport(
        clip = clip,
        base = base,
        baseAvailable = baseSpend != null,
        total = money(total),
        baseTotal = baseSpend?.let { money(it.total) },
        totalDelta = baseSpend?.let { delta(it.total, total) },
        rows = present.sortedByDescending { it.amount.amountMinor } + gone,
    )
}

data class CategoryDetail(
    val categoryId: CategoryId,
    val clip: PeriodClip,
    val amount: Money,
    val delta: Delta?,
    /** amount / net expense of all categories; `null` when that is not positive. */
    val shareOfAll: Double?,
    val operationCount: Int,
    /** Twelve months ending with the last month of the period; the current month is partial. */
    val months: List<MonthAmount>,
    /** The three full months before the last month of the period; `null` when the history is shorter. */
    val average3: Money?,
    /** The trend line of the category over six full months; `null` without enough history or below the threshold. */
    val trend: CategoryTrend?,
    val subcategories: List<SubcategoryShare>,
)

data class SubcategoryShare(
    val categoryId: CategoryId,
    val isParentItself: Boolean,
    val amount: Money,
    val operationCount: Int,
    val delta: Delta?,
)

fun AnalyticsBook.category(
    categoryId: CategoryId,
    period: AnalyticsPeriod,
    base: ComparisonBase = ComparisonBase.AVERAGE_3,
    tagId: TagId? = null,
): CategoryDetail {
    val clip = period.clip(today)
    val byTop = periodSpend(period, tagId)
    val byEnvelope = periodSpend(period, tagId, byTop = false)
    val baseSpend = baseSpend(period, base, tagId)
    val amount = byTop[categoryId] ?: 0L
    val allTotal = if (tagId == null) byTop.values.sum() else periodSpend(period, null).values.sum()

    val months = monthRange(period.lastMonth.plusMonths(-11), period.lastMonth).map { month ->
        val through = minOf(month.lastDay, today)
        MonthAmount(month, money(spend(month.firstDay, through, tagId)[categoryId] ?: 0L), month.lastDay > today)
    }
    val threeBefore = monthRange(period.lastMonth.plusMonths(-3), period.lastMonth.plusMonths(-1))
    val start = historyStart?.yearMonth
    val average3 = if (start != null && threeBefore.first() >= start && threeBefore.last().lastDay < today) {
        money(roundDiv(threeBefore.sumOf { spend(it.firstDay, it.lastDay, tagId)[categoryId] ?: 0L }, 3))
    } else {
        null
    }

    val through = clip.through
    val counts = HashMap<CategoryId, Int>()
    for (month in monthRange(period.from.yearMonth, through.yearMonth)) {
        for (flow in byMonth[month]?.flows.orEmpty()) {
            if (flow.type == FlowType.EXPENSE && flow.date >= period.from && flow.date <= through &&
                flow.topCategoryId == categoryId && (tagId == null || tagId in flow.tagIds)
            ) {
                counts.merge(flow.categoryId, 1, Int::plus)
            }
        }
    }
    val envelopes = (byEnvelope.keys + baseSpend?.byEnvelope?.keys.orEmpty()).filter { isWithin(it, categoryId) }.filter {
        (byEnvelope[it] ?: 0L) != 0L || (baseSpend?.byEnvelope?.get(it) ?: 0L) != 0L
    }
    val subcategories = envelopes.map { id ->
        SubcategoryShare(
            categoryId = id,
            isParentItself = id == categoryId,
            amount = money(byEnvelope[id] ?: 0L),
            operationCount = counts[id] ?: 0,
            delta = baseSpend?.let { delta(it.byEnvelope[id] ?: 0L, byEnvelope[id] ?: 0L) },
        )
    }.sortedByDescending { it.amount.amountMinor }

    return CategoryDetail(
        categoryId = categoryId,
        clip = clip,
        amount = money(amount),
        delta = baseSpend?.let { delta(it.byTop[categoryId] ?: 0L, amount) },
        shareOfAll = if (allTotal > 0) amount.toDouble() / allTotal else null,
        operationCount = counts.entries.filter { isWithin(it.key, categoryId) }.sumOf { it.value },
        months = months,
        average3 = average3,
        trend = if (tagId == null) trendOf(categoryId, period) else null,
        subcategories = subcategories,
    )
}
