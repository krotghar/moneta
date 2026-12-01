package app.moneytracker.feature.accounts.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.ChipRow
import app.moneytracker.core.designsystem.component.FabMenuItem
import app.moneytracker.core.designsystem.component.LinkField
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtFabStack
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.RuDatePickerDialog
import app.moneytracker.core.designsystem.component.TextInputField
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.feature.accounts.logic.AccountForm
import app.moneytracker.feature.accounts.logic.SUGGESTED_CURRENCIES
import app.moneytracker.feature.accounts.logic.fullDate
import app.moneytracker.feature.accounts.logic.typeLabel
import app.moneytracker.feature.accounts.ui.HeaderIconButton

private val typeOrder = listOf(
    AccountType.CASH, AccountType.CARD, AccountType.BANK_ACCOUNT, AccountType.DEPOSIT, AccountType.LOAN,
)

/**
 * The account form, shared by creating and editing. In editing ([onArchiveToggle], [onDelete] are set) the FAB
 * stack also offers «Скрыть счёт» / «Вернуть счёт» and «Удалить счёт». The text state lives here, [initial] resets it.
 */
@Composable
internal fun AccountFormContent(
    title: String,
    initial: AccountForm,
    onSave: (AccountForm) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onArchiveToggle: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    var form by remember(initial) { mutableStateOf(initial) }
    var datePickerOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    // Declared after the card's handler, so it takes «back» first and closes only the menu.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )

    Box(modifier.fillMaxSize().background(colors.surface)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1, end = Spacing.space4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderIconButton("arrow_back", "Назад", onBack)
                Text(title, style = MoneyTrackerTheme.typography.titleLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4),
                verticalArrangement = Arrangement.spacedBy(Spacing.space3),
            ) {
                Labeled("Название") {
                    TextInputField("edit", form.name, { form = form.copy(name = it) }, placeholder = "Например, Карта Ameria")
                }
                Labeled("Тип") {
                    ChipRow {
                        typeOrder.forEach { type ->
                            MtFilterChip(typeLabel(type), selected = form.type == type, onClick = { form = form.copy(type = type) })
                        }
                    }
                }
                Labeled("Валюта") {
                    TextInputField(
                        icon = "payments",
                        value = form.currency,
                        onValueChange = { form = form.copy(currency = it.uppercase().take(3)) },
                        placeholder = "AMD",
                    )
                    ChipRow(Modifier.padding(top = Spacing.space2)) {
                        SUGGESTED_CURRENCIES.forEach { code ->
                            MtFilterChip(code, selected = form.currency == code, onClick = { form = form.copy(currency = code) })
                        }
                    }
                }
                Labeled("Начальный остаток") {
                    TextInputField(
                        "account_balance_wallet",
                        form.startBalance,
                        { form = form.copy(startBalance = it) },
                        placeholder = "0",
                        visualTransformation = GroupedAmountTransformation,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                Labeled("Дата начала") {
                    LinkField("calendar_today", fullDate(form.startDate), { datePickerOpen = true })
                }
                // An existing account changes the flag only in its card, where P7 asks for confirmation.
                if (onArchiveToggle == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Учитывать в бюджете",
                            style = MoneyTrackerTheme.typography.titleMedium,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = form.inBudget, onCheckedChange = { form = form.copy(inBudget = it) })
                    }
                }
                Column(Modifier.height(88.dp)) {}
            }
        }
        MtFabStack(
            mainText = "Сохранить",
            mainIcon = "check",
            onMain = { onSave(form) },
            items = buildList {
                if (onArchiveToggle != null) {
                    add(
                        FabMenuItem(
                            if (initial.archived) "Вернуть счёт" else "Скрыть счёт",
                            if (initial.archived) "visibility" else "visibility_off",
                            onClick = onArchiveToggle,
                        ),
                    )
                }
                if (onDelete != null) add(FabMenuItem("Удалить счёт", "delete", danger = true) { deleteOpen = true })
            },
            expanded = menuExpanded,
            onExpandedChange = { menuExpanded = it },
        )
    }

    if (datePickerOpen) {
        RuDatePickerDialog(
            initial = form.startDate,
            onPick = { form = form.copy(startDate = it); datePickerOpen = false },
            onDismiss = { datePickerOpen = false },
            confirmLabel = "Выбрать",
        )
    }
    if (deleteOpen && onDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text("Удалить счёт?") },
            text = { Text("Счёт «${initial.name}» исчезнет из списка. Если на него ссылаются операции, удалить его нельзя — тогда его можно скрыть.") },
            confirmButton = { MtButton("Удалить", { deleteOpen = false; onDelete() }, variant = ButtonVariant.Text, contentColor = colors.error) },
            dismissButton = { MtButton("Отмена", { deleteOpen = false }, variant = ButtonVariant.Text) },
        )
    }
}

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Text(label, style = MoneyTrackerTheme.typography.labelMedium, color = MoneyTrackerTheme.colors.onSurfaceVariant)
        content()
    }
}

