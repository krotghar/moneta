package app.moneta.feature.accounts.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.account.AccountId
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.card.LoanRowState
import app.moneta.feature.accounts.logic.AccountErrors
import app.moneta.feature.accounts.ui.HeaderIconButton
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private val DATE_WIDTH = 120.dp
private val START_PADDING = 56.dp
private val END_PADDING = 24.dp
private val WIDE_TABLE_MAX_WIDTH = 960.dp

/** The full schedule of a loan (`LoanScheduleRoute`): landscape only, a table with interest and principal. */
@Composable
fun LoanScheduleScreen(navigator: Navigator, accountId: String) {
    RequestLandscape()
    val id = runCatching { AccountId(Uuid.parse(accountId)) }.getOrNull()
    if (id == null) {
        ScheduleFrame("", "", navigator::navigateBack) { Message(AccountErrors.NOT_FOUND) }
        return
    }
    val viewModel = koinViewModel<LoanScheduleViewModel>(key = accountId) { parametersOf(id) }
    val state by viewModel.state.collectAsState()
    when (val current = state) {
        LoanScheduleUiState.Loading -> Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface))
        LoanScheduleUiState.NotFound -> ScheduleFrame("", "", navigator::navigateBack) { Message(AccountErrors.NOT_FOUND) }
        is LoanScheduleUiState.Content -> LoanScheduleContent(current.schedule, navigator::navigateBack)
    }
}

@Composable
internal fun LoanScheduleContent(schedule: LoanScheduleUi, onBack: () -> Unit) {
    ScheduleFrame(schedule.title, schedule.summary, onBack) {
        if (schedule.rows.isEmpty()) {
            Message(schedule.note.orEmpty())
        } else {
            ScheduleTable(schedule)
        }
    }
}

@Composable
private fun ScheduleFrame(title: String, summary: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            HeaderIconButton("arrow_back", "Назад", onBack)
            Text(title, style = MonetaTheme.typography.titleLarge, color = colors.onSurface, maxLines = 1, modifier = Modifier.weight(1f))
            Text(summary, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(end = Spacing.space3))
        }
        content()
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MonetaTheme.typography.bodyLarge,
        color = MonetaTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(start = START_PADDING, end = END_PADDING, top = Spacing.space4),
    )
}

@Composable
private fun ScheduleTable(schedule: LoanScheduleUi) {
    val colors = MonetaTheme.colors
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = schedule.firstVisible)
    // On a wide window the table keeps a readable width at the middle instead of spreading over the whole of it.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(if (isWideLayout()) Modifier.widthIn(max = WIDE_TABLE_MAX_WIDTH).fillMaxSize() else Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = START_PADDING, end = END_PADDING).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Дата", style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.width(DATE_WIDTH))
                listOf("Платёж", "Проценты", "Тело", "Остаток").forEach {
                    Text(it, style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
            LazyColumn(Modifier.weight(1f), state = listState) {
                itemsIndexed(schedule.rows) { _, row ->
                    val color = when (row.state) {
                        LoanRowState.Paid -> colors.onSurfaceVariant
                        LoanRowState.Next -> MonetaTheme.extendedColors.planned
                        LoanRowState.Future -> colors.onSurface
                    }
                    val weight = if (row.state == LoanRowState.Next) FontWeight.SemiBold else FontWeight.Normal
                    Row(
                        Modifier.fillMaxWidth().height(40.dp).padding(start = START_PADDING, end = END_PADDING),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(Modifier.width(DATE_WIDTH), horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                            if (row.state == LoanRowState.Paid) MtIcon("check", size = 14.dp, tint = MonetaTheme.extendedColors.amountIncome)
                            Text(row.date, style = MonetaTheme.typography.bodySmall.copy(fontWeight = weight), color = color, maxLines = 1)
                        }
                        listOf(row.payment, row.interest, row.principal, row.remaining).forEach {
                            Cell(it, color, weight, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cell(text: String, color: Color, weight: FontWeight, modifier: Modifier) {
    Text(
        text,
        style = MonetaTheme.amountTypography.small.copy(fontWeight = weight),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}
