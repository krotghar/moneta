package app.moneta.feature.operations.recurring

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFab
import app.moneta.core.designsystem.component.MtSkeleton
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.content.MoneyRowContent
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.content.RowAvatar
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.text.SectionName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.RecurringFormRoute as RecurringFormDestination
import app.moneta.feature.operations.recurring.logic.RecurringListUi
import app.moneta.feature.operations.recurring.logic.RecurringRowUi
import app.moneta.feature.operations.recurring.wide.RecurringSection
import org.koin.compose.viewmodel.koinViewModel

private const val FINISHED_ALPHA = 0.64f

private const val EMPTY_TITLE = "Регулярных пока нет"

@Composable
internal fun RecurringListRoute(navigator: Navigator) {
    if (isWideLayout()) {
        RecurringSection(header = { actions -> MtSectionHeader(SectionName.Recurring.short, onBack = navigator::navigateBack, actions = actions) })
        return
    }
    val viewModel = koinViewModel<RecurringListViewModel>()
    val state by viewModel.state.collectAsState()
    RecurringListScreen(
        state = state,
        onBack = navigator::navigateBack,
        onOpen = { id -> navigator.navigateTo(RecurringFormDestination(recurringId = id.value.toString())) },
        onNew = { navigator.navigateTo(RecurringFormDestination()) },
    )
}

@Composable
private fun RecurringListScreen(
    state: RecurringListState,
    onBack: () -> Unit,
    onOpen: (RecurringOperationId) -> Unit,
    onNew: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        Column(Modifier.fillMaxSize()) {
            RulesHeader(onBack)
            when (state) {
                RecurringListState.Loading -> MtSkeleton(SkeletonKind.Rows)
                is RecurringListState.Ready ->
                    if (state.list.isEmpty) EmptyRules(onNew) else RuleList(state.list, onOpen)
            }
        }
        if (state is RecurringListState.Ready && !state.list.isEmpty) {
            MtFab(onClick = onNew, contentDescription = NEW_RULE_TITLE, modifier = Modifier.align(Alignment.BottomEnd).padding(Spacing.space4))
        }
    }
}

@Composable
private fun RulesHeader(onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) { MtIcon("arrow_back", contentDescription = "Назад", tint = MonetaTheme.colors.onSurface) }
        Text(
            SectionName.Recurring.short,
            style = MonetaTheme.typography.titleLarge,
            color = MonetaTheme.colors.onSurface,
            modifier = Modifier.weight(1f).padding(horizontal = Spacing.space1),
            maxLines = 1,
        )
    }
}

@Composable
private fun RuleList(list: RecurringListUi, onOpen: (RecurringOperationId) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        if (list.active.isNotEmpty()) {
            item(key = "active-caption") { Caption("Активные · ${list.active.size}", "следующая") }
            items(list.active, key = { it.id.value.toString() }) { RuleRow(it, onClick = { onOpen(it.id) }) }
        }
        if (list.finished.isNotEmpty()) {
            item(key = "finished-caption") { Caption("Завершённые · ${list.finished.size}", null, topPadding = Spacing.space4) }
            items(list.finished, key = { it.id.value.toString() }) { RuleRow(it, onClick = { onOpen(it.id) }, modifier = Modifier.alpha(FINISHED_ALPHA)) }
        }
    }
}

@Composable
private fun Caption(start: String, end: String?, topPadding: androidx.compose.ui.unit.Dp = Spacing.space2) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = topPadding, bottom = Spacing.space1),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(start, style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
        if (end != null) Text(end, style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun RuleRow(row: RecurringRowUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val stacked = LocalDensity.current.fontScale >= 1.5f
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        contentAlignment = Alignment.CenterStart,
    ) {
        MoneyRowContent(
            title = row.title,
            amount = formatAmount(row.amount, ruleSign(row.amountKind)),
            stacked = stacked,
            avatar = if (stacked) null else ({ RowAvatar(row.avatar) }),
            subtitle = {
                Text(
                    withCurrencyGlyphs(row.subtitle),
                    style = MonetaTheme.roles.sub,
                    color = colors.onSurfaceVariant,
                    maxLines = if (stacked) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            amountColor = if (row.amountKind == AmountKind.Income) extended.amountIncome else colors.onSurface,
            second = row.next,
            secondColor = if (row.overdue) extended.planned else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyRules(onNew: () -> Unit) {
    MtEmpty(MtIcons.PLANNED, EMPTY_TITLE, Modifier.fillMaxSize()) {
        MtButton(NEW_RULE_TITLE, onNew, icon = "add")
    }
}

internal fun ruleSign(kind: AmountKind): AmountSign = when (kind) {
    AmountKind.Expense, AmountKind.PlannedExpense -> AmountSign.Minus
    AmountKind.Income, AmountKind.PlannedIncome -> AmountSign.Plus
    else -> AmountSign.None
}
