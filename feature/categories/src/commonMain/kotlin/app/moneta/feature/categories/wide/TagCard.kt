package app.moneta.feature.categories.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.categories.logic.DirectoryRow

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagCard(
    item: DirectoryRow.TagItem,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onSetHidden: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MonetaTheme.colors
    val count = item.operationCount
    Column(Modifier.fillMaxSize()) {
        MtCardHeader(item.tag.name, onClose, subtitle = if (item.tag.archived) "Скрытая метка" else "Метка")
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Стоит на $count ${ruPlural(count, "операции", "операциях", "операциях")}",
                style = MonetaTheme.typography.bodyMedium,
                color = colors.onSurface,
            )
            if (count > 0) {
                Text("Сначала снимите её с операций или скройте", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WideButton("Изменить", onEdit)
            WideButton(if (item.tag.archived) "Показать" else "Скрыть", { onSetHidden(!item.tag.archived) }, style = WideButtonStyle.Outlined)
            WideButton("Удалить", onDelete, style = WideButtonStyle.Outlined, enabled = count == 0)
        }
    }
}
