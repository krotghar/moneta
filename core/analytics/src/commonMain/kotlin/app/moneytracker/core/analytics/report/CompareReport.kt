package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.PeriodClip
import app.moneytracker.core.analytics.clip
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.recurring.RecurringPatternKey
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlin.math.abs

data class CompareReport(
    val clip: PeriodClip,
    val base: ComparisonBase,
    val baseAvailable: Boolean,
    val current: Money,
    val baseAmount: Money?,
    val delta: Delta?,
    /** Categories that grew by at least the threshold, the biggest first. */
    val increased: List<CategoryDelta>,
    /** Categories that shrank by at least the threshold, the biggest first. */
    val decreased: List<CategoryDelta>,
)

data class CategoryDelta(val categoryId: CategoryId, val delta: Delta, val hint: DeltaHint?)

sealed interface DeltaHint {
    data object NewCategory : DeltaHint
    data class PriceIncrease(val patternKey: RecurringPatternKey, val since: LocalDate) : DeltaHint
}

/** A category shows up in the comparison when it moved by at least this many units of the main currency. */
const val COMPARE_THRESHOLD_UNITS = 500L

fun AnalyticsBook.compare(
    period: AnalyticsPeriod,
    base: ComparisonBase = ComparisonBase.PREVIOUS,
    tagId: TagId? = null,
): CompareReport {
    val clip = period.clip(today)
    val current = periodSpend(period, tagId)
    val total = current.values.sum()
    val baseSpend = baseSpend(period, base, tagId)
        ?: return CompareReport(clip, base, false, money(total), null, null, emptyList(), emptyList())
    val threshold = minorThreshold(COMPARE_THRESHOLD_UNITS)
    val deltas = (current.keys + baseSpend.byTop.keys).map { id ->
        id to delta(baseSpend.byTop[id] ?: 0L, current[id] ?: 0L)
    }.filter { abs(it.second.diff.amountMinor) >= threshold }
    val increasing = deltas.filter { it.second.diff.amountMinor > 0 }
    val patterns = if (increasing.any { !it.second.isNew }) recurring().patterns else emptyList()
    val increased = increasing.map { (id, delta) ->
        CategoryDelta(id, delta, if (delta.isNew) DeltaHint.NewCategory else priceIncrease(patterns, id, period))
    }
    val decreased = deltas.filter { it.second.diff.amountMinor < 0 }.map { (id, delta) -> CategoryDelta(id, delta, null) }
    return CompareReport(
        clip = clip,
        base = base,
        baseAvailable = true,
        current = money(total),
        baseAmount = money(baseSpend.total),
        delta = delta(baseSpend.total, total),
        increased = increased.sortedByDescending { it.delta.diff.amountMinor },
        decreased = decreased.sortedBy { it.delta.diff.amountMinor },
    )
}

/** The price rise of a subscription of this top category that happened inside the period. */
private fun AnalyticsBook.priceIncrease(
    patterns: List<RecurringPattern>,
    top: CategoryId,
    period: AnalyticsPeriod,
): DeltaHint.PriceIncrease? = patterns.firstNotNullOfOrNull { pattern ->
    val change = pattern.priceChange ?: return@firstNotNullOfOrNull null
    val category = pattern.categoryId ?: CategoryId.UNCATEGORIZED
    if (isWithin(category, top) && change.since >= period.from && change.since <= period.to) {
        DeltaHint.PriceIncrease(pattern.key, change.since)
    } else {
        null
    }
}
