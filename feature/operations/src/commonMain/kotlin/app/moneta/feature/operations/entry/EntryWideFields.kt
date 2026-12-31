package app.moneta.feature.operations.entry

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.KeypadFocus
import app.moneta.core.designsystem.component.MtChipsFormField
import app.moneta.core.designsystem.component.MtLinkFormField
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtTagChip
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.GoalRowUi
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.table.logic.CategoryMenu
import kotlinx.datetime.LocalDate
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

/*
 * The fields of the form where the keypad is not drawn. Every choice gives the keys back to the amount: the next Enter is
 * to save, not to open the field again.
 */

/** «Счёт», or «Откуда» and «Куда» of a transfer with the balances they will have. */
@Composable
internal fun EntryWideAccounts(state: EntryUiState.Ready, viewModel: EntryViewModel, keysFocus: KeypadFocus) {
    // A menu holds every account: no «Ещё» beside it.
    LaunchedEffect(viewModel) { viewModel.expandAccounts() }
    fun then(select: (AccountId) -> Unit): (AccountId) -> Unit = { id ->
        select(id)
        keysFocus.requestFocus()
    }
    if (state.kind == EntryKind.Transfer) {
        AccountMenu("Откуда", state.fromAccountName, state.fromAccounts, state.fromBalance, then(viewModel::selectAccount))
        AccountMenu("Куда", state.toAccountName, state.toAccounts, state.toBalance, then(viewModel::selectToAccount))
    } else {
        AccountMenu("Счёт", state.fromAccountName, state.fromAccounts, balance = null, then(viewModel::selectAccount))
    }
}

@Composable
private fun AccountMenu(label: String, value: String, accounts: List<AccountChipUi>, balance: BalanceUi?, onSelect: (AccountId) -> Unit) {
    MtMenuFormField(
        label = label,
        value = value,
        entries = accounts.map { MtMenuEntry.Item(it.name, icon = it.icon, selected = it.selected, onClick = { onSelect(it.id) }) },
        placeholder = "Выберите",
        hint = balance?.text,
        hintAlarm = balance?.negative == true,
    )
}

@Composable
internal fun EntryWideGoal(row: GoalRowUi, onSelect: (SavingsGoalId?) -> Unit) {
    MtChipsFormField(
        label = row.label,
        options = row.options,
        selected = row.options.firstOrNull { it.selected },
        onSelect = { onSelect(it.goalId) },
        optionText = { "${it.name} · ${it.caption}" },
        hint = row.note,
    )
}

/** Under the accounts: the category, the payee, the tags, the comment and the date. */
@Composable
internal fun EntryWideDetails(
    state: EntryUiState.Ready,
    viewModel: EntryViewModel,
    keysFocus: KeypadFocus,
    comment: Modifier,
    onPayee: () -> Unit,
    onTags: () -> Unit,
    onDate: () -> Unit,
    onNewCategory: () -> Unit,
) {
    if (state.categoryMode != CategoryMode.None) CategoryField(state, viewModel, keysFocus, onNewCategory)
    if (state.showPayee) {
        MtLinkFormField("Получатель", onPayee) { LinkValue(state.payeeName, "Из последних") }
    }
    if (state.showTags) {
        MtLinkFormField("Метки", onTags) {
            if (state.tagLabels.isEmpty()) LinkValue("", "Добавить") else state.tagLabels.forEach { MtTagChip(it.name, it.color) }
        }
    }
    MtTextFormField("Комментарий", state.comment, viewModel::setComment, comment)
    EntryDateField(state.date, state.futureNote, onDate)
}

/** The date of the form: a tap opens the calendar. */
@Composable
internal fun EntryDateField(date: LocalDate, hint: String?, onClick: () -> Unit) {
    val todaySource = koinInject<TodaySource>()
    val today by remember(todaySource) { todaySource.observeToday() }.collectAsState(null)
    MtLinkFormField("Дата", onClick, hint = hint) {
        LinkValue(RuDates.dayWithWeekday(date, today), "")
        MtIcon("arrow_drop_down", size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
    }
}

/** The last line of a menu of categories: off to make one more. */
internal fun List<MtMenuEntry>.withNewCategory(onClick: () -> Unit): List<MtMenuEntry> =
    this + MtMenuEntry.Item("Новая категория", icon = "add", onClick = onClick)

@Composable
private fun RowScope.LinkValue(value: String, placeholder: String) {
    Text(
        withCurrencyGlyphs(value.ifEmpty { placeholder }),
        Modifier.weight(1f),
        style = MonetaTheme.typography.bodyMedium,
        color = if (value.isEmpty()) MonetaTheme.colors.onSurfaceVariant else MonetaTheme.colors.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CategoryField(state: EntryUiState.Ready, viewModel: EntryViewModel, keysFocus: KeypadFocus, onNewCategory: () -> Unit) {
    val repository = koinInject<CategoryRepository>()
    val categories by remember(repository) { repository.observeCategories(includeArchived = true) }.collectAsState(emptyList())
    val noneTitle = state.categoryItems.firstOrNull { it.key == EntryUiMapper.NO_CATEGORY_KEY }?.name ?: NO_CATEGORY_TITLE
    val extended = MonetaTheme.extendedColors
    MtMenuFormField(
        label = if (state.categoryMode == CategoryMode.TransferOptional) "Из конверта" else "Категория",
        value = categories.firstOrNull { it.id == state.selectedCategoryId }?.name ?: noneTitle,
        entries = CategoryMenu.entries(
            mode = state.categoryMode,
            categories = categories,
            current = state.selectedCategoryId,
            envelopes = state.envelopes.mapKeys { CategoryId(Uuid.parse(it.key)) },
            colorOf = { extended.category(it) },
            noneTitle = noneTitle,
            onPick = {
                viewModel.selectCategory(it)
                keysFocus.requestFocus()
            },
        ).withNewCategory(onNewCategory),
        sign = CategoryMenu.sign(categories, state.selectedCategoryId).icon,
        signColor = extended.category(CategoryMenu.sign(categories, state.selectedCategoryId).color),
        searchHint = "Категория: начните печатать",
        hint = state.refundNote,
    )
}
