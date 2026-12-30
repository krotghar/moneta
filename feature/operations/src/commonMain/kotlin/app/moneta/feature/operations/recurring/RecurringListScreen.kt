package app.moneta.feature.operations.recurring

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFab
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.OperationAvatar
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
private const val EMPTY_TEXT = "Аренда, подписки, зарплата — заведите один раз, и они будут ждать в ленте подтверждения."
private const val NEW_RULE = "Новая регулярная"
private const val HELP = "Регулярные сами не проводятся: в ленте они ждут «Провести» или «Пропустить»."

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
                RecurringListState.Loading -> Unit
                is RecurringListState.Ready ->
                    if (state.list.isEmpty) EmptyRules(onNew) else RuleList(state.list, onOpen)
            }
        }
        if (state is RecurringListState.Ready && !state.list.isEmpty) {
            MtFab(onClick = onNew, contentDescription = NEW_RULE, modifier = Modifier.align(Alignment.BottomEnd).padding(Spacing.space4))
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
    LazyColumn(Modifier.fillMaxSize()) {
        if (list.active.isNotEmpty()) {
            item(key = "active-caption") { Caption("Активные · ${list.active.size}", "следующая") }
            items(list.active, key = { it.id.value.toString() }) { RuleRow(it, onClick = { onOpen(it.id) }) }
        }
        if (list.finished.isNotEmpty()) {
            item(key = "finished-caption") { Caption("Завершённые · ${list.finished.size}", null, topPadding = Spacing.space4) }
            items(list.finished, key = { it.id.value.toString() }) { RuleRow(it, onClick = { onOpen(it.id) }, modifier = Modifier.alpha(FINISHED_ALPHA)) }
        }
        item(key = "help") {
            Row(
                Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                MtIcon("info", size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
                Text(HELP, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
            }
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
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (val avatar = row.avatar) {
            is OperationAvatar.Category -> CategoryAvatar(avatar.icon, avatar.color)
            OperationAvatar.Transfer -> Box(
                Modifier.size(40.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { MtIcon(MtIcons.TRANSFER, tint = colors.onSurfaceVariant) }
        }
        Column(Modifier.weight(1f)) {
            Text(row.title, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                withCurrencyGlyphs(row.subtitle),
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Amount(row.amount, row.amountKind, style = MonetaTheme.amountTypography.medium)
            Text(row.next, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun EmptyRules(onNew: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxSize().padding(horizontal = Spacing.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.CenterVertically),
    ) {
        MtIcon(MtIcons.PLANNED, size = 40.dp, tint = MonetaTheme.extendedColors.planned)
        Text(EMPTY_TITLE, style = MonetaTheme.typography.titleMedium, color = colors.onSurface, textAlign = TextAlign.Center)
        Text(EMPTY_TEXT, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        MtButton(NEW_RULE, onNew, Modifier.padding(top = Spacing.space2), icon = "add")
    }
}
