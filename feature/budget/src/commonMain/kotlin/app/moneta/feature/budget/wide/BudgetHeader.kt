package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtMoreButton
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import kotlinx.datetime.YearMonth

/** «Бюджет», the month with its arrows, «Прошлые месяцы» ([past] is `null` where there are none) and «⋮». */
@Composable
internal fun BudgetHeader(
    month: YearMonth,
    past: Boolean?,
    onBack: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onTogglePast: () -> Unit,
    onNewCategory: () -> Unit,
    onEditCategories: () -> Unit,
) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(start = if (onBack != null) 8.dp else 18.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) WideIconButton("arrow_back", "Назад", onBack)
        Text("Бюджет", style = MonetaTheme.typography.headlineSmall, color = colors.onSurface, maxLines = 1)
        Spacer(Modifier.width(10.dp))
        WideIconButton("chevron_left", "Предыдущий месяц", onPrevious)
        Text(
            RuDates.title(month),
            Modifier.width(128.dp),
            style = MonetaTheme.typography.titleSmall,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        WideIconButton("chevron_right", "Следующий месяц", onNext)
        Spacer(Modifier.weight(1f))
        if (past != null) MtFilterChip("Прошлые месяцы", past, onTogglePast, leadingIcon = "view_column")
        MtMoreButton(
            listOf(
                FabMenuItem("Новая категория", "add", onClick = onNewCategory),
                FabMenuItem("Изменить категории", "edit", onClick = onEditCategories),
            ),
        )
    }
}
