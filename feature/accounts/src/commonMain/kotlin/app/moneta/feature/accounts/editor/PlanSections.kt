package app.moneta.feature.accounts.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.ChipRow
import app.moneta.core.designsystem.component.DialogSystemBars
import app.moneta.core.designsystem.component.LinkField
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.PayoffChoice
import app.moneta.feature.accounts.logic.fullDate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

private val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
private val integer = KeyboardOptions(keyboardType = KeyboardType.Number)

internal const val GOAL_DATE_HINT = "Дата не обязательна. С датой покажем, сколько примерно откладывать в месяц."

private fun payoffLabel(choice: PayoffChoice): String = when (choice) {
    PayoffChoice.Monthly -> "ежемесячно"
    PayoffChoice.Quarterly -> "ежеквартально"
    PayoffChoice.Yearly -> "ежегодно"
    PayoffChoice.AtEnd -> "в конце срока"
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MonetaTheme.typography.titleSmall, color = MonetaTheme.colors.onSurface, modifier = Modifier.padding(top = Spacing.space2))
}

/** The fields of a deposit: rate, end, how often interest is paid and where it goes. */
@Composable
internal fun DepositSection(form: AccountForm, onChange: (AccountForm) -> Unit) {
    var endPicker by remember { mutableStateOf(false) }
    var payoffSheet by remember { mutableStateOf(false) }
    SectionTitle("Вклад")
    Labeled("Ставка, годовых") {
        TextInputField("percent", form.rate, { onChange(form.copy(rate = it)) }, placeholder = "9", keyboardOptions = decimal)
    }
    Labeled("До") {
        LinkField("event", form.depositEnd?.let(::fullDate).orEmpty(), { endPicker = true }, placeholder = "Без срока")
        if (form.depositEnd != null) {
            MtButton("Убрать срок", { onChange(form.copy(depositEnd = null)) }, variant = ButtonVariant.Text)
        }
    }
    Labeled("Проценты") {
        val tail = if (form.payoff == PayoffChoice.AtEnd) "" else ", ${form.depositOpen.day}-го"
        LinkField("today", payoffLabel(form.payoff) + tail, { payoffSheet = true })
    }
    if (form.payoff != PayoffChoice.AtEnd) {
        Labeled("Куда") {
            ChipRow {
                MtFilterChip("на этот вклад", selected = form.capitalize, onClick = { onChange(form.copy(capitalize = true)) })
                MtFilterChip("на другой счёт", selected = !form.capitalize, onClick = { onChange(form.copy(capitalize = false)) })
            }
        }
    }
    if (endPicker) {
        RuDatePickerDialog(
            initial = form.depositEnd ?: form.depositOpen,
            onPick = { onChange(form.copy(depositEnd = it)); endPicker = false },
            onDismiss = { endPicker = false },
            confirmLabel = "Выбрать",
        )
    }
    if (payoffSheet) PayoffSheet(form, onChange) { payoffSheet = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PayoffSheet(form: AccountForm, onChange: (AccountForm) -> Unit, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    var openPicker by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = MtShapes.sheet, containerColor = colors.surfaceContainerLow, scrimColor = colors.scrim) {
        DialogSystemBars()
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = Spacing.space4).padding(bottom = Spacing.space4),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            Text("Проценты", style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
            ChipRow {
                PayoffChoice.entries.forEach {
                    MtFilterChip(payoffLabel(it), selected = form.payoff == it, onClick = { onChange(form.copy(payoff = it)) })
                }
            }
            Labeled("Дата открытия") {
                LinkField("calendar_today", fullDate(form.depositOpen), { openPicker = true })
            }
            MtButton("Готово", onDismiss, variant = ButtonVariant.Tonal)
        }
    }
    if (openPicker) {
        RuDatePickerDialog(
            initial = form.depositOpen,
            onPick = { onChange(form.copy(depositOpen = it)); openPicker = false },
            onDismiss = { openPicker = false },
            confirmLabel = "Выбрать",
        )
    }
}

/** The fields of a loan: amount, rate, issue month and term, payment day and kind, an optional hand-set payment. */
@Composable
internal fun LoanSection(form: AccountForm, today: LocalDate, onChange: (AccountForm) -> Unit) {
    var issuedPicker by remember { mutableStateOf(false) }
    var daySheet by remember { mutableStateOf(false) }
    SectionTitle("Кредит")
    Labeled("Сумма кредита") {
        TextInputField(
            "payments",
            form.loanAmount,
            { onChange(form.copy(loanAmount = it)) },
            placeholder = "0",
            visualTransformation = GroupedAmountTransformation,
            keyboardOptions = decimal,
        )
    }
    Labeled("Ставка, годовых") {
        TextInputField("percent", form.rate, { onChange(form.copy(rate = it)) }, placeholder = "14", keyboardOptions = decimal)
    }
    Labeled("Выдан · срок") {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.Top) {
            LinkField("event", RuDates.monthName(form.issued, 0), { issuedPicker = true }, modifier = Modifier.weight(1f))
            TextInputField(
                "schedule",
                form.termMonths,
                { onChange(form.copy(termMonths = it.filter(Char::isDigit).take(3))) },
                modifier = Modifier.weight(1f),
                placeholder = "мес.",
                keyboardOptions = integer,
            )
        }
    }
    Labeled("День платежа") {
        LinkField("today", "${form.payDay}-го", { daySheet = true })
    }
    Labeled("Платёж") {
        ChipRow {
            MtFilterChip("аннуитет", selected = form.paymentKind == LoanPaymentKind.ANNUITY, onClick = { onChange(form.copy(paymentKind = LoanPaymentKind.ANNUITY)) })
            MtFilterChip(
                "дифференцированный",
                selected = form.paymentKind == LoanPaymentKind.DIFFERENTIATED,
                onClick = { onChange(form.copy(paymentKind = LoanPaymentKind.DIFFERENTIATED)) },
            )
        }
        form.paymentHint(today)?.let {
            Text(it, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.space1))
        }
    }
    Labeled("Платёж вручную") {
        TextInputField(
            "edit",
            form.manualPayment,
            { onChange(form.copy(manualPayment = it)) },
            placeholder = "По графику",
            visualTransformation = GroupedAmountTransformation,
            keyboardOptions = decimal,
        )
    }
    if (issuedPicker) {
        RuDatePickerDialog(
            initial = LocalDate(form.issued.year, form.issued.month, 1),
            onPick = { onChange(form.copy(issued = YearMonth(it.year, it.month))); issuedPicker = false },
            onDismiss = { issuedPicker = false },
            confirmLabel = "Выбрать",
        )
    }
    if (daySheet) PayDaySheet(form.payDay, { onChange(form.copy(payDay = it)) }) { daySheet = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PayDaySheet(selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, shape = MtShapes.sheet, containerColor = colors.surfaceContainerLow, scrimColor = colors.scrim) {
        DialogSystemBars()
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = Spacing.space4).padding(bottom = Spacing.space4),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            Text("День платежа", style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
            ChipRow {
                (1..AccountForm.MAX_PAY_DAY).forEach { day ->
                    MtFilterChip("$day", selected = selected == day, onClick = { onPick(day); onDismiss() })
                }
            }
        }
    }
}

/** The goal of an account: a switch, an amount and an optional date. */
@Composable
internal fun GoalSection(form: AccountForm, onChange: (AccountForm) -> Unit) {
    val colors = MonetaTheme.colors
    var datePicker by remember { mutableStateOf(false) }
    val on = form.goalActive()
    SectionTitle("Цель")
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        MtIcon("flag", tint = colors.primary)
        Text("Копить на этом счёте", style = MonetaTheme.typography.titleMedium, color = colors.onSurface, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = { onChange(form.copy(goalOn = it)) })
    }
    if (on) {
        Labeled("Сумма") {
            TextInputField(
                "payments",
                form.goalAmount,
                { onChange(form.copy(goalAmount = it)) },
                placeholder = "0",
                visualTransformation = GroupedAmountTransformation,
                keyboardOptions = decimal,
            )
        }
        Labeled("К дате") {
            LinkField("event", form.goalDate?.let(::fullDate).orEmpty(), { datePicker = true }, placeholder = "Без даты")
            if (form.goalDate != null) MtButton("Убрать дату", { onChange(form.copy(goalDate = null)) }, variant = ButtonVariant.Text)
        }
        Text(GOAL_DATE_HINT, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    if (datePicker) {
        RuDatePickerDialog(
            initial = form.goalDate ?: form.startDate,
            onPick = { onChange(form.copy(goalDate = it)); datePicker = false },
            onDismiss = { datePicker = false },
            confirmLabel = "Выбрать",
        )
    }
}
