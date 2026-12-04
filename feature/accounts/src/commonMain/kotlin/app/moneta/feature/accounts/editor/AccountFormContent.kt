package app.moneta.feature.accounts.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.ChipRow
import app.moneta.core.designsystem.component.DialogSystemBars
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.LinkField
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.mapping.FORM_BANKS
import app.moneta.core.designsystem.mapping.bankName
import app.moneta.core.designsystem.mapping.bankSourceLabel
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.rate.Bank
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.PaymentChoice
import app.moneta.feature.accounts.logic.SUGGESTED_CURRENCIES
import app.moneta.feature.accounts.logic.fullDate
import app.moneta.feature.accounts.logic.typeLabel
import app.moneta.feature.accounts.ui.HeaderIconButton
import kotlinx.datetime.LocalDate

/** The room under the last field for the «⋮» and «Сохранить» FABs (56 + 40 + gaps). */
private val FAB_STACK_SPACE = 160.dp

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
    today: LocalDate,
) {
    val colors = MonetaTheme.colors
    var form by remember(initial) { mutableStateOf(initial) }
    var datePickerOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var bankSheetOpen by remember { mutableStateOf(false) }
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
                Text(title, style = MonetaTheme.typography.titleLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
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
                if (form.type == AccountType.CARD) {
                    Labeled("Банк для курса покупок в валюте") {
                        LinkField(
                            "account_balance",
                            bankFieldText(form.rateBank),
                            { bankSheetOpen = true },
                            trailingIcon = "arrow_drop_down",
                        )
                    }
                    Labeled("Платёжная система") {
                        ChipRow {
                            paymentOptions.forEach { (choice, label) ->
                                MtFilterChip(label, selected = form.paymentChoice == choice, onClick = { form = form.copy(paymentChoice = choice) })
                            }
                        }
                        Text(
                            "Покупку не в долларах Visa сначала переводит в доллары и добавляет 2 % — учтём при пересчёте.",
                            style = MonetaTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(top = Spacing.space1),
                        )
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
                            style = MonetaTheme.typography.titleMedium,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = form.inBudget, onCheckedChange = { form = form.copy(inBudget = it) })
                    }
                }
                if (!form.inBudget) {
                    val on = form.savingsOn()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Учитывать в сбережениях",
                                style = MonetaTheme.typography.titleMedium,
                                color = colors.onSurface,
                            )
                            Text(
                                if (on) "Остаток входит в «Запас» в аналитике"
                                else "В «Запас» не входит — по умолчанию так у кредита",
                                style = MonetaTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Switch(checked = on, onCheckedChange = { form = form.copy(countInSavings = it) })
                    }
                }
                when (form.type) {
                    AccountType.DEPOSIT -> DepositSection(form) { form = it }
                    AccountType.LOAN -> LoanSection(form, today) { form = it }
                    else -> Unit
                }
                if (form.type != AccountType.LOAN) GoalSection(form) { form = it }
                Column(Modifier.height(FAB_STACK_SPACE)) {}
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

    if (bankSheetOpen) {
        BankSheet(
            selected = form.rateBank,
            onPick = { form = form.copy(rateBank = it) },
            onDismiss = { bankSheetOpen = false },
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

private val paymentOptions = listOf(
    PaymentChoice.Visa to "Visa",
    PaymentChoice.Mastercard to "Mastercard",
    PaymentChoice.Other to "Другая",
)

private fun bankFieldText(bank: Bank?): String =
    if (bank == null) "Не задан — по курсу ЦБ Армении" else "${bankName(bank)} · ${bankSourceLabel(bank).substringBefore(" · ")}"

@Composable
internal fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Text(label, style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
        content()
    }
}

private const val RATE_AM_URL = "https://rate.am"

/** «Банк для курса»: which bank's rate converts a purchase in another currency; no bank — the official rate. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BankSheet(selected: Bank?, onPick: (Bank?) -> Unit, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = MtShapes.sheet,
        containerColor = colors.surfaceContainerLow,
        scrimColor = colors.scrim,
    ) {
        DialogSystemBars()
        Column(Modifier.navigationBarsPadding().padding(bottom = Spacing.space4)) {
            Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Банк для курса", style = typography.titleMedium, color = colors.onSurface)
                Text(
                    "Покупку в другой валюте пересчитаем по курсу этого банка за сегодня. За прошлые дни и без банка — по курсу ЦБ.",
                    style = typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                BankRow("block", "Не задан", "по курсу ЦБ Армении", selected == null) {
                    onPick(null)
                    onDismiss()
                }
                FORM_BANKS.forEach { bank ->
                    BankRow("account_balance", bankName(bank), bankSourceLabel(bank), selected == bank) {
                        onPick(bank)
                        onDismiss()
                    }
                }
            }
            val linkStyle = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline))
            Text(
                buildAnnotatedString {
                    append("Курс ${bankName(Bank.IDBANK)} — ")
                    withLink(LinkAnnotation.Url(RATE_AM_URL, linkStyle)) { append("по данным rate.am") }
                    append(".")
                },
                style = typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
            )
        }
    }
}

@Composable
private fun BankRow(icon: String, name: String, caption: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(name, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
            Text(caption, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (selected) MtIcon("check", tint = colors.primary)
    }
}
