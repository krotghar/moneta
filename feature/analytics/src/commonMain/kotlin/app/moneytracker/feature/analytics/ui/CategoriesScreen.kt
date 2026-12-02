package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.report.CategoriesReport
import app.moneytracker.core.analytics.report.ComparisonBase
import app.moneytracker.core.analytics.report.categories
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.ShareBarRow
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.navigation.AnalyticsCategoryRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.ReportData

internal data class CategoriesParams(val base: ComparisonBase, val tagId: TagId?)

@Composable
internal fun CategoriesScreen(nav: ReportNav) {
    val viewModel = reportViewModel("categories", CategoriesParams(ComparisonBase.PREVIOUS, null)) { book, period, params ->
        book.categories(period, params.base, params.tagId)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val params by viewModel.params.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Расходы по категориям",
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        belowPeriod = { data ->
            CategoriesChips(
                data = data,
                tagId = params.tagId,
                onBase = { base -> viewModel.updateParams { it.copy(base = base) } },
                onTag = { tag -> viewModel.updateParams { it.copy(tagId = tag) } },
            )
        },
    ) { data ->
        val report = data.report
        val tagName = params.tagId?.let { data.refs.tagName(it) }
        item("total") { CategoriesTotal(report, data, tagName) }
        val present = report.rows.filter { it.amount.amountMinor != 0L }
        if (present.isEmpty()) {
            item("empty") { OverviewInfoNote("Расходов за период нет.", Modifier.padding(vertical = 8.dp)) }
        }
        val max = present.maxOfOrNull { it.amount.amountMinor }?.takeIf { it > 0 }?.toFloat() ?: 1f
        report.rows.forEach { row ->
            item(row.categoryId.value.toString()) {
                ShareBarRow(
                    name = data.refs.categoryName(row.categoryId),
                    amount = row.amount.text(),
                    fraction = (row.amount.amountMinor / max).coerceIn(0f, 1f),
                    modifier = Modifier.padding(vertical = 7.dp),
                    share = if (row.amount.amountMinor > 0) percentText(row.share) else null,
                    avatar = data.refs.avatar(row.categoryId),
                    delta = row.delta?.toDeltaValue(),
                    onClick = { nav.open(AnalyticsCategoryRoute(row.categoryId.value.toString())) },
                )
            }
        }
        item("footer") {
            Text(
                "Только бюджетные счета, как в конвертах. Переводы между своими счетами не считаются, возвраты уменьшают " +
                    "расход категории. Суммы в других валютах пересчитаны в основную валюту по курсу ЦБ на день операции.",
                style = MoneyTrackerTheme.typography.bodySmall,
                color = MoneyTrackerTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun CategoriesChips(
    data: ReportData<CategoriesReport>,
    tagId: TagId?,
    onBase: (ComparisonBase) -> Unit,
    onTag: (TagId?) -> Unit,
) {
    var baseMenu by remember { mutableStateOf(false) }
    var tagMenu by remember { mutableStateOf(false) }
    val report = data.report
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            MtFilterChip(
                comparisonBaseLabel(report.base, data.period, report.clip),
                selected = false,
                onClick = { baseMenu = true },
                dropdown = true,
                compact = true,
            )
            DropdownMenu(expanded = baseMenu, onDismissRequest = { baseMenu = false }) {
                comparisonBaseOptions(data.period).forEachIndexed { index, label ->
                    DropdownMenuItem(text = { Text(label) }, onClick = {
                        baseMenu = false
                        onBase(ComparisonBase.entries[index])
                    })
                }
            }
        }
        val tagName = tagId?.let { data.refs.tagName(it) }
        if (tagId != null) {
            RemovableChip("#${tagName.orEmpty()}", onRemove = { onTag(null) })
        } else if (data.refs.tags.isNotEmpty()) {
            Box {
                MtFilterChip("Метки", selected = false, onClick = { tagMenu = true }, dropdown = true, compact = true)
                DropdownMenu(expanded = tagMenu, onDismissRequest = { tagMenu = false }) {
                    data.refs.tags.filter { !it.archived }.forEach { tag ->
                        DropdownMenuItem(text = { Text("#${tag.name}") }, onClick = {
                            tagMenu = false
                            onTag(tag.id)
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoriesTotal(report: CategoriesReport, data: ReportData<CategoriesReport>, tagName: String?) {
    val colors = MoneyTrackerTheme.colors
    val count = report.rows.count { it.amount.amountMinor != 0L }
    val delta = report.totalDelta
    val note = buildList {
        if (tagName != null) add("с меткой #$tagName")
        if (report.baseAvailable && delta != null) {
            add(deltaAgainst(comparisonBaseLabel(report.base, data.period, report.clip), delta))
        }
        if (tagName == null) add(categoriesCount(count))
        if (!report.baseAvailable) add("сравнить не с чем — истории пока мало")
    }.joinToString(" · ")
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            withCurrencyGlyphs(report.total.text()),
            style = MoneyTrackerTheme.amountTypography.large,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        Text(withCurrencyGlyphs(note), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
