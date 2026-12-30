package app.moneta.feature.analytics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsFlowFilter
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.flows
import app.moneta.core.analytics.report.CategoryDetail
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.category
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.tag.TagId
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.state.ReportData

/**
 * The filters of the category screen: the route's tag, and the subcategory picked under the chart in [pickedIn].
 */
internal data class CategoryParams(
    val tagId: TagId? = null,
    val pick: CategoryId? = null,
    val pickedIn: AnalyticsPeriod? = null,
) {
    fun pickIn(period: AnalyticsPeriod): CategoryId? = pick?.takeIf { pickedIn == period }

    /** Another period drops the pick, so coming back to [pickedIn] shows the whole category again. */
    fun forPeriod(period: AnalyticsPeriod): CategoryParams =
        if (pickedIn != null && pickedIn != period) copy(pick = null, pickedIn = null) else this

    /** A tap on a subcategory row: picks it, or drops it when it is already picked. */
    fun toggle(subcategory: CategoryId, period: AnalyticsPeriod): CategoryParams =
        if (pickIn(period) == subcategory) copy(pick = null, pickedIn = null) else copy(pick = subcategory, pickedIn = period)
}

/** The category report and its operations in the period, narrowed to [pick] when it is set. */
internal class CategoryReport(val detail: CategoryDetail, val ops: FlowSelection, val pick: CategoryId?)

/** The whole category with its subcategories, or only the operations of [pick] (the parent's own when it is the category). */
internal fun categoryOpsFilter(categoryId: CategoryId, period: AnalyticsPeriod, tagId: TagId?, pick: CategoryId?) =
    AnalyticsFlowFilter(period = period, categoryId = pick ?: categoryId, includeSubcategories = pick == null, tagId = tagId)

internal fun categoryReport(book: AnalyticsBook, categoryId: CategoryId, period: AnalyticsPeriod, params: CategoryParams): CategoryReport {
    val pick = params.pickIn(period)
    return CategoryReport(
        detail = book.category(categoryId, period, ComparisonBase.AVERAGE_3, params.tagId),
        ops = book.flows(categoryOpsFilter(categoryId, period, params.tagId, pick)),
        pick = pick,
    )
}

/** «В ноябре трат в «Кафе» не было»; another period — «За период …»; [ownOnly] — «… в «Кафе» без подкатегории …». */
internal fun noCategoryOpsText(period: AnalyticsPeriod, name: String, ownOnly: Boolean = false): String {
    val head = (period as? AnalyticsPeriod.Month)?.let { "В ${RuDates.prepositional(it.month)}" } ?: "За период"
    return "$head трат в «$name»${if (ownOnly) " без подкатегории" else ""} не было"
}

/** «Операции · ноябрь» and the operations of the period by day, as in the feed; a tap opens the editor. */
internal fun LazyListScope.categoryOps(
    data: ReportData<CategoryReport>,
    periodName: String,
    onRemovePick: () -> Unit,
    nav: ReportNav,
) {
    val report = data.report
    val selection = report.ops
    val currency = data.book.mainCurrency
    item(key = "ops-head") {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Операции · $periodName", style = MonetaTheme.typography.titleSmall, color = MonetaTheme.colors.onSurface)
            NumberText(signedFlowsText(selection.flows, currency), style = MonetaTheme.typography.titleSmall)
        }
    }
    val pick = report.pick
    if (pick != null || selection.count > 0) {
        item(key = "ops-meta") {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pick != null) {
                    val name = if (pick == report.detail.categoryId) "Без подкатегории" else data.refs.categoryName(pick)
                    RemovableChip(name, onRemove = onRemovePick)
                }
                if (selection.count > 0) {
                    Text(opsSummary(selection.count, dayMode = false), style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant)
                }
            }
        }
    }
    if (selection.count == 0) {
        item(key = "ops-empty") {
            val ownOnly = pick == report.detail.categoryId
            OverviewInfoNote(
                noCategoryOpsText(data.period, data.refs.categoryName(pick ?: report.detail.categoryId), ownOnly),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                icon = "receipt_long",
            )
        }
        return
    }
    groupByDay(selection.flows).forEach { (date, flows) ->
        item(key = "day-$date") { ListHeader(RuDates.dayHeader(date, data.today), trailing = signedFlowsText(flows, currency)) }
        items(flows, key = { "op-${it.operationId.value}" }) { flow ->
            FlowRow(flow, data.refs, title = data.refs.categoryName(flow.categoryId)) {
                nav.open(OperationEditorRoute(flow.operationId.value.toString()))
            }
        }
    }
}
