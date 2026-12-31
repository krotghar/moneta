package app.moneta.feature.operations.entry.debt

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.withNewCategory
import app.moneta.feature.operations.table.logic.CategoryMenu
import org.koin.compose.koinInject

/* The fields of a debt where a keyboard types the amount: of a new debt, of its edit and of «Провести». */

internal const val NEW_PERSON_TEXT = "Новый человек"

/** The amount with what stands between the two and what becomes of it. */
@Composable
internal fun DebtAmountField(state: DebtEntryUiState.Ready, onPlace: (String, Int) -> Unit, modifier: Modifier, error: String? = null) {
    AmountField(
        value = state.amount.value,
        currency = state.amount.currency,
        label = state.amount.label,
        footer = state.footer?.start,
        footerEnd = state.footer?.end,
        footerWraps = true,
        kind = state.amount.kind,
        showCaret = state.keypadVisible,
        caret = state.amount.caret,
        onCaret = { position -> onPlace(state.amount.value, position) },
        error = error != null,
        hint = error,
        modifier = modifier,
    )
    state.otherCurrencyNote?.let {
        Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
    }
}

/** A menu of people, its last line — a new one; [newName] is not `null` while that one is typed. */
@Composable
internal fun DebtPersonFields(
    state: DebtEntryUiState.Ready,
    newName: String?,
    onSelect: (PayeeId) -> Unit,
    onNew: () -> Unit,
    onName: (String) -> Unit,
    canAdd: Boolean = true,
    modifier: Modifier = Modifier,
    nameModifier: Modifier = Modifier,
    error: String? = null,
) {
    val people = state.people.map { person ->
        MtMenuEntry.Item(person.name, icon = "person", selected = newName == null && person.selected, onClick = { onSelect(person.id) })
    }
    val nameFocus = remember { FocusRequester() }
    var asked by remember { mutableStateOf(false) }
    val new = MtMenuEntry.Item(NEW_PERSON_TEXT, icon = "person_add", selected = newName != null) {
        asked = true
        onNew()
    }
    MtMenuFormField(
        label = "Человек",
        value = if (newName != null) NEW_PERSON_TEXT else state.people.firstOrNull { it.selected }?.name.orEmpty(),
        entries = if (canAdd) people + new else people,
        modifier = modifier,
        placeholder = "Выберите",
        error = error.takeIf { newName == null },
    )
    if (newName != null) {
        // Asked from the menu, the name is what is typed next.
        LaunchedEffect(asked) {
            if (!asked) return@LaunchedEffect
            withFrameNanos {}
            nameFocus.requestFocus()
            asked = false
        }
        MtTextFormField("Имя", newName, onName, nameModifier.focusRequester(nameFocus), placeholder = "Как зовут", error = error)
    }
}

@Composable
internal fun DebtAccountField(
    state: DebtEntryUiState.Ready,
    onSelect: (AccountId) -> Unit,
    modifier: Modifier = Modifier,
    currencyOf: (AccountId) -> String? = { null },
    error: String? = null,
) {
    MtMenuFormField(
        label = "Счёт",
        value = state.accounts.firstOrNull { it.selected }?.name.orEmpty(),
        entries = state.accounts.map { account ->
            MtMenuEntry.Item(
                text = account.name,
                icon = account.icon,
                trailing = currencyOf(account.id),
                selected = account.selected,
                onClick = { onSelect(account.id) },
            )
        },
        modifier = modifier,
        placeholder = "Выберите счёт",
        error = error,
        hint = state.freeNote,
    )
}

/** [onNewCategory] — `null` where there is no way to the categories from. */
@Composable
internal fun DebtEnvelopeField(state: DebtEntryUiState.Ready, onPick: (CategoryId?) -> Unit, onNewCategory: (() -> Unit)? = null) {
    val envelope = state.envelope ?: return
    val repository = koinInject<CategoryRepository>()
    val categories by remember(repository) { repository.observeCategories(includeArchived = true) }.collectAsState(emptyList())
    val extended = MonetaTheme.extendedColors
    val entries = CategoryMenu.entries(
        mode = CategoryMode.Expense,
        categories = categories,
        current = envelope.selectedId,
        envelopes = emptyMap(),
        colorOf = { extended.category(it) },
        noneTitle = Words.NO_CATEGORY,
        onPick = onPick,
    )
    MtMenuFormField(
        label = "Из конверта",
        value = categories.firstOrNull { it.id == envelope.selectedId }?.name ?: Words.NO_CATEGORY,
        entries = if (onNewCategory == null) entries else entries.withNewCategory(onNewCategory),
        sign = CategoryMenu.sign(categories, envelope.selectedId).icon,
        signColor = extended.category(CategoryMenu.sign(categories, envelope.selectedId).color),
        searchHint = "Категория",
    )
}
