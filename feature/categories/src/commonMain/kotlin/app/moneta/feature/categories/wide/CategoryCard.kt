package app.moneta.feature.categories.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.feature.categories.logic.DirectoryRow
import kotlinx.datetime.LocalDate

/** The category that is shown; «Изменить» and what can be done with it at the bottom. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryCard(
    item: DirectoryRow.CategoryItem,
    parentName: String?,
    today: LocalDate?,
    canDelete: Boolean,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onArchive: () -> Unit,
    onUnarchive: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        MtCardHeader(item.category.name, onClose, subtitle = item.kindText)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            CategoryAvatar(item.visual.icon, item.visual.color)
            CardLine("Вид", item.kindText)
            CardLine("Группа", parentName ?: "Без группы")
            CardLine("Операций", item.operationCount.toString())
            CardLine("Последняя", item.lastDate?.let { RuDates.dayMonthShort(it, today) } ?: "—")
            CardLine("Распределено", item.allocated?.let { formatAmount(it, AmountSign.Auto) } ?: "—")
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WideButton("Изменить", onEdit)
            when {
                item.category.archived -> WideButton("Вернуть из архива", onUnarchive, style = WideButtonStyle.Outlined)
                canDelete -> WideButton("Удалить", onDelete, style = WideButtonStyle.Outlined)
                else -> WideButton("В архив", onArchive, style = WideButtonStyle.Outlined)
            }
        }
    }
}
