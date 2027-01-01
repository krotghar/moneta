package app.moneta.feature.budget.wide

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMoreButton
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.feature.budget.ui.monthChoices
import kotlinx.datetime.YearMonth

/**
 * «Бюджет», the month with its arrows, «Прошлые месяцы» ([past] is `null` where there are none) and «⋮». The arrows stop
 * at the edges of [months]; the month itself opens the list of them.
 */
@Composable
internal fun BudgetHeader(
    month: YearMonth,
    months: ClosedRange<YearMonth>?,
    past: Boolean?,
    onBack: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    /** Before the list of months opens. */
    onPick: () -> Unit,
    onShow: (YearMonth) -> Unit,
    onTogglePast: () -> Unit,
    onNewCategory: () -> Unit,
    onEditCategories: () -> Unit,
) {
    val colors = MonetaTheme.colors
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var choosing by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = if (onBack != null) 8.dp else 18.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) WideIconButton("arrow_back", "Назад", onBack)
        Text("Бюджет", style = MonetaTheme.roles.title, color = colors.onSurface, maxLines = 1)
        Spacer(Modifier.width(10.dp))
        WideIconButton("chevron_left", "Предыдущий месяц", onPrevious, enabled = months == null || month > months.start)
        Box(
            Modifier
                .width(128.dp)
                .height(denseHeight(32.dp))
                .clip(MtShapes.sm)
                .onGloballyPositioned { anchor = it.boundsInWindow() }
                .clickable(role = Role.Button, onClickLabel = "Выбрать месяц") {
                    onPick()
                    choosing = true
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                RuDates.title(month),
                style = MonetaTheme.roles.label.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        WideIconButton("chevron_right", "Следующий месяц", onNext, enabled = months == null || month < months.endInclusive)
        Spacer(Modifier.weight(1f))
        if (past != null) MtFilterChip("Прошлые месяцы", past, onTogglePast, leadingIcon = "view_column")
        MtMoreButton(
            listOf(
                FabMenuItem("Новая категория", "add", onClick = onNewCategory),
                FabMenuItem("Изменить категории", "edit", onClick = onEditCategories),
            ),
        )
    }
    if (choosing) {
        MtAnchoredMenu(
            anchor,
            monthChoices(months, month).map { MtMenuEntry.Item(RuDates.title(it), selected = it == month) { onShow(it) } },
            onDismiss = { choosing = false },
        )
    }
}
