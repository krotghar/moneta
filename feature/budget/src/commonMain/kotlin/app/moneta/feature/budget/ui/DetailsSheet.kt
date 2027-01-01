package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import app.moneta.core.designsystem.component.BreakdownAlert
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.content.EnvelopeNoteLine
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.DetailAction
import app.moneta.feature.budget.state.DetailActionKind
import app.moneta.feature.budget.state.detailsOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/**
 * The card of an envelope or of a group: what it has and of what, what can be done, what is awaited and every operation
 * of the month. Without [onAction] (in «Распределить», over a form) it only shows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailsSheet(
    state: BudgetUiState.Ready,
    categoryId: CategoryId,
    current: YearMonth,
    list: LazyListState,
    onAction: ((DetailAction) -> Unit)?,
    onOpen: (CategoryId) -> Unit,
    onOpenOperation: ((OperationId) -> Unit)? = null,
    onPostRecurring: ((RecurringOperationId, LocalDate) -> Unit)? = null,
    /** A card over «Распределить»: the money of a group has no field there, so its card offers to change it. */
    onEditGroup: (() -> Unit)? = null,
    overAmount: Boolean = false,
) {
    val details = remember(state, categoryId, current, onAction == null, onEditGroup == null, overAmount) {
        detailsOf(state, categoryId, current, overForm = onAction == null, editsGroup = onEditGroup != null, overAmount = overAmount)
    }
    val act: ((DetailAction) -> Unit)? = onAction ?: onEditGroup?.let { edit -> { _ -> edit() } }
    val stacked = LocalDensity.current.fontScale >= 1.5f
    SheetList(inSheet = true, list) {
        if (details == null) {
            item {
                Text(
                    "В этом месяце у категории нет конверта",
                    style = MonetaTheme.roles.body,
                    color = MonetaTheme.colors.onSurfaceVariant,
                    modifier = Modifier.padding(Spacing.space4),
                )
            }
            return@SheetList
        }
        item(key = "head") { SheetHead(details.title, details.subtitle, details.visual) }
        item(key = "hero") {
            val extended = MonetaTheme.extendedColors
            SheetHero(
                details.amount,
                when {
                    details.amount.amountMinor > 0 -> extended.budgetOk
                    details.amount.amountMinor < 0 -> extended.budgetOver
                    else -> MonetaTheme.colors.onSurfaceVariant
                },
            )
        }
        item(key = "lines") { LinesCard(details.sum) }
        details.warning?.let { item(key = "warning") { BreakdownAlert(it, Modifier.padding(top = Spacing.space2)) } }
        details.note?.let {
            item(key = "note") { EnvelopeNoteLine(it, stacked, Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space2)) }
        }
        if (details.actions.isNotEmpty() && act != null) {
            item(key = "actions") {
                val short = details.actions.any { it.kind == DetailActionKind.CoverFromFree }
                FlowRow(
                    Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
                    verticalArrangement = Arrangement.spacedBy(Spacing.space2),
                ) {
                    details.actions.forEach { action ->
                        MtButton(
                            actionText(action),
                            { act(action) },
                            variant = variantOf(action.kind, short),
                            icon = when (action.kind) {
                                DetailActionKind.CoverFromFree -> "input"
                                DetailActionKind.Edit -> "edit"
                                DetailActionKind.Take, DetailActionKind.Give -> "swap_horiz"
                                DetailActionKind.ReturnRest -> "undo"
                            },
                        )
                    }
                }
            }
        }
        if (details.planned.isNotEmpty()) {
            item(key = "planned") {
                ListHeader(
                    title = expectedSheetTitle(state.month),
                    trailing = formatAmount(-details.plannedTotal, AmountSign.Auto),
                    planned = true,
                    stacked = stacked,
                )
            }
            items(details.planned, key = { "planned-${it.recurringId.value}-${it.date}" }) { planned ->
                PlannedLine(planned.row, onPostRecurring?.let { post -> { post(planned.recurringId, planned.date) } })
            }
        }
        details.shortage?.let {
            item(key = "shortage") { EnvelopeNoteLine(it, stacked, Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1)) }
        }
        if (details.children.isNotEmpty()) {
            item(key = "children") { ListHeader(title = SUBCATEGORIES) }
            items(details.children, key = { "child-${it.first.value}" }) { (id, row) -> EnvelopeRow(row, onClick = { onOpen(id) }) }
        }
        if (details.operations.isNotEmpty()) {
            item(key = "operations") { ListHeader(title = operationsTitle(details.operations.size, state.month), stacked = stacked) }
            items(details.operations, key = { "operation-${it.operationId?.value}" }) { MoneyLine(it, onOpenOperation) }
        }
        item(key = "end") { Spacer(Modifier.height(Spacing.space2)) }
    }
}

/** The main button is filled, the one after it tonal. */
private fun variantOf(kind: DetailActionKind, short: Boolean): ButtonVariant = when (kind) {
    DetailActionKind.CoverFromFree -> ButtonVariant.Filled
    DetailActionKind.Take -> if (short) ButtonVariant.Tonal else ButtonVariant.Outlined
    DetailActionKind.Edit -> if (short) ButtonVariant.Outlined else ButtonVariant.Tonal
    DetailActionKind.Give, DetailActionKind.ReturnRest -> ButtonVariant.Outlined
}
