package app.moneta.feature.accounts.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtChipsFormField
import app.moneta.core.designsystem.component.MtDateFormField
import app.moneta.core.designsystem.component.MtFormHeader
import app.moneta.core.designsystem.component.MtFormPair
import app.moneta.core.designsystem.component.MtFormState
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtSwitchFormField
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.mtFormButton
import app.moneta.core.designsystem.component.mtLayerOpening
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.formatShortDate
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.FORM_BANKS
import app.moneta.core.designsystem.mapping.bankName
import app.moneta.core.designsystem.mapping.bankSourceLabel
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.plan.LoanSchedule
import app.moneta.core.model.account.plan.schedule
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.Bank
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountFormResult
import app.moneta.feature.accounts.logic.PaymentChoice
import app.moneta.feature.accounts.logic.PayoffChoice
import app.moneta.feature.accounts.logic.SUGGESTED_CURRENCIES
import app.moneta.feature.accounts.logic.budgetFormHint
import app.moneta.feature.accounts.logic.typeLabel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

internal const val BUDGET_RECOUNT_NOTE = "У счёта есть операции: бюджет прошлых месяцев пересчитается"
private const val CURRENCY_LOCKED_NOTE = "Валюту нельзя менять: по счёту есть операции"
private const val RATE_AM_URL = "https://rate.am"

private val wideTypes = listOf(
    AccountType.CASH, AccountType.CARD, AccountType.BANK_ACCOUNT, AccountType.DEPOSIT, AccountType.LOAN,
)

/**
 * The fields of the account form in a card of a wide window: one form for a card, a deposit and a loan. The state is
 * [draft] over [initial]; [hasOperations] — the account is edited and already has operations.
 */
@Composable
internal fun AccountFormFields(
    draft: AccountDraft,
    initial: AccountForm,
    today: LocalDate,
    formState: MtFormState,
    hasOperations: Boolean = false,
) {
    val form = draft.value(initial)
    // Over what is typed now, not over the form of the last frame: two fields may change before the next one.
    fun set(change: AccountForm.() -> AccountForm) = draft.edit(draft.value(initial).change(), initial)
    val errors = (form.validate() as? AccountFormResult.Invalid)?.errors.orEmpty()
    fun error(field: String): String? {
        if (draft.refused != field) return null
        return errors.firstOrNull { it.field == field }?.text ?: draft.refusal(form, wide = true)?.takeIf { it.field == field }?.text
    }

    MtTextFormField(
        "Название",
        form.name,
        { set { copy(name = it) } },
        Modifier.formField(formState, AccountField.NAME, first = true),
        placeholder = "Например, Карта для покупок",
        error = error(AccountField.NAME),
    )
    MtChipsFormField("Тип", wideTypes, form.type, { set { copy(type = it) } }, ::typeLabel)
    MtTextFormField(
        "Валюта",
        form.currency,
        { set { copy(currency = it.uppercase().take(3)) } },
        Modifier.formField(formState, AccountField.CURRENCY),
        placeholder = "AMD",
        error = error(AccountField.CURRENCY),
        hint = CURRENCY_LOCKED_NOTE.takeIf { hasOperations },
        enabled = !hasOperations,
    )
    if (!hasOperations) {
        MtChipsFormField("Частые валюты", SUGGESTED_CURRENCIES, form.currency, { set { copy(currency = it) } }, { it })
    }
    if (form.type == AccountType.CARD) {
        BankFields(form, ::set)
    }
    MtFormPair {
        MtTextFormField(
            "Начальный остаток",
            form.startBalance,
            { set { copy(startBalance = it) } },
            Modifier.weight(1f).formField(formState, AccountField.BALANCE),
            placeholder = "0",
            error = error(AccountField.BALANCE),
            hint = loanBalanceNote(form),
            keyboardType = KeyboardType.Decimal,
        )
        DateField(
            "На дату",
            AccountField.START_DATE,
            form.startDate,
            draft,
            today,
            formState,
            error = error(AccountField.START_DATE),
            modifier = Modifier.weight(1f),
        ) { date -> date?.let { set { copy(startDate = it) } } }
    }
    val budgetOn = form.budgetOn()
    MtSwitchFormField("Учитывать в бюджете", budgetOn, { set { copy(inBudget = it) } }, hint = budgetFormHint(budgetOn))
    if (hasOperations && budgetOn != initial.budgetOn()) {
        Text(BUDGET_RECOUNT_NOTE, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.extendedColors.budgetWarn)
    }
    if (!budgetOn) {
        val on = form.savingsOn()
        MtSwitchFormField(
            "Учитывать в сбережениях",
            on,
            { set { copy(countInSavings = it) } },
            hint = if (on) "Остаток входит в «Запас» в аналитике" else "В «Запас» не входит — по умолчанию так у кредита",
        )
    }
    when (form.type) {
        AccountType.DEPOSIT -> DepositFields(form, initial, draft, today, formState, ::error, ::set)
        AccountType.LOAN -> LoanFields(form, today, formState, ::error, ::set)
        else -> Unit
    }
}

@Composable
private fun DateField(
    label: String,
    field: String,
    value: LocalDate?,
    draft: AccountDraft,
    today: LocalDate,
    formState: MtFormState,
    error: String?,
    modifier: Modifier = Modifier,
    allowed: (LocalDate) -> Boolean = { true },
    placeholder: String = "дд.мм.гггг",
    clearLabel: String? = null,
    onDate: (LocalDate?) -> Unit,
) {
    MtDateFormField(
        label,
        draft.dateText(field, value),
        { text, date ->
            val cleared = clearLabel != null && text.isBlank()
            val read = date != null || cleared
            draft.typeDate(field, text, if (read) date else value, read)
            if (read) onDate(date)
        },
        today,
        modifier.formField(formState, field),
        allowed = allowed,
        placeholder = placeholder,
        error = error,
        clearLabel = clearLabel,
    )
}

@Composable
private fun BankFields(form: AccountForm, set: (AccountForm.() -> AccountForm) -> Unit) {
    val none = "Не задан — по курсу ЦБ Армении"
    MtMenuFormField(
        "Банк для курса покупок в валюте",
        form.rateBank?.let { "${bankName(it)} · ${bankSourceLabel(it).substringBefore(" · ")}" } ?: none,
        buildList {
            add(MtMenuEntry.Item(none, selected = form.rateBank == null) { set { copy(rateBank = null) } })
            FORM_BANKS.forEach { bank ->
                add(MtMenuEntry.Item(bankName(bank), selected = form.rateBank == bank) { set { copy(rateBank = bank) } })
            }
        },
    )
    if (form.rateBank == Bank.IDBANK) RateAmNote()
    MtChipsFormField(
        "Платёжная система",
        listOf(PaymentChoice.Visa, PaymentChoice.Mastercard, PaymentChoice.Other),
        form.paymentChoice,
        { set { copy(paymentChoice = it) } },
        { if (it == PaymentChoice.Other) "Другая" else it.name },
        hint = "Покупку не в долларах Visa сначала переводит в доллары и добавляет 2 % — учтём при пересчёте.",
    )
}

@Composable
private fun RateAmNote() {
    val colors = MonetaTheme.colors
    val link = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline))
    Text(
        buildAnnotatedString {
            append("Курс ${bankName(Bank.IDBANK)} — ")
            withLink(LinkAnnotation.Url(RATE_AM_URL, link)) { append("по данным rate.am") }
        },
        style = MonetaTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
}

@Composable
private fun DepositFields(
    form: AccountForm,
    initial: AccountForm,
    draft: AccountDraft,
    today: LocalDate,
    formState: MtFormState,
    error: (String) -> String?,
    set: (AccountForm.() -> AccountForm) -> Unit,
) {
    MtFormHeader("Вклад")
    MtFormPair {
        MtTextFormField(
            "Ставка, % годовых",
            form.rate,
            { set { copy(rate = it) } },
            Modifier.weight(1f).formField(formState, AccountField.RATE),
            placeholder = "9",
            error = error(AccountField.RATE),
            keyboardType = KeyboardType.Decimal,
        )
        DateField(
            "Открыт",
            AccountField.DEPOSIT_OPEN,
            form.depositOpen,
            draft,
            today,
            formState,
            error(AccountField.DEPOSIT_OPEN),
            Modifier.weight(1f),
        ) { date ->
            date?.let {
                draft.forgetDate(AccountField.DEPOSIT_END)
                set { copy(depositOpen = it) }
            }
        }
    }
    DateField(
        "До",
        AccountField.DEPOSIT_END,
        form.depositEnd,
        draft,
        today,
        formState,
        error(AccountField.DEPOSIT_END),
        // A date without a year is the nearest one after the opening; a saved one passes whatever it is.
        allowed = { it > form.depositOpen || it == initial.depositEnd },
        placeholder = "Без срока",
        clearLabel = "Без срока",
    ) { set { copy(depositEnd = it) } }
    val day = if (form.payoff == PayoffChoice.AtEnd) null else "${form.depositOpen.day}-го числа"
    MtChipsFormField(
        "Проценты",
        PayoffChoice.entries,
        form.payoff,
        { set { copy(payoff = it) } },
        ::payoffText,
        hint = day,
    )
    if (form.payoff != PayoffChoice.AtEnd) {
        MtChipsFormField(
            "Куда приходят",
            listOf(true, false),
            form.capitalize,
            { set { copy(capitalize = it) } },
            { if (it) "На этот вклад" else "На другой счёт" },
        )
    }
}

private fun payoffText(choice: PayoffChoice): String = when (choice) {
    PayoffChoice.Monthly -> "Каждый месяц"
    PayoffChoice.Quarterly -> "Квартал"
    PayoffChoice.Yearly -> "Год"
    PayoffChoice.AtEnd -> "В конце"
}

@Composable
private fun LoanFields(
    form: AccountForm,
    today: LocalDate,
    formState: MtFormState,
    error: (String) -> String?,
    set: (AccountForm.() -> AccountForm) -> Unit,
) {
    MtFormHeader("Кредит")
    MtFormPair {
        MtTextFormField(
            "Сумма кредита",
            form.loanAmount,
            { set { copy(loanAmount = it) } },
            Modifier.weight(1f).formField(formState, AccountField.LOAN_AMOUNT),
            placeholder = "0",
            error = error(AccountField.LOAN_AMOUNT),
            keyboardType = KeyboardType.Decimal,
        )
        MtTextFormField(
            "Ставка, % годовых",
            form.rate,
            { set { copy(rate = it) } },
            Modifier.weight(1f).formField(formState, AccountField.RATE),
            placeholder = "14",
            error = error(AccountField.RATE),
            keyboardType = KeyboardType.Decimal,
        )
    }
    IssuedField(form.issued) { set { copy(issued = it) } }
    MtFormPair {
        MtTextFormField(
            "Срок, мес.",
            form.termMonths,
            { set { copy(termMonths = it) } },
            Modifier.weight(1f).formField(formState, AccountField.TERM),
            placeholder = "мес.",
            error = error(AccountField.TERM),
            keyboardType = KeyboardType.Number,
        )
        MtMenuFormField(
            "День платежа",
            "${form.payDay}-го",
            (1..AccountForm.MAX_PAY_DAY).map { day ->
                MtMenuEntry.Item("$day-го", selected = day == form.payDay) { set { copy(payDay = day) } }
            },
            Modifier.weight(1f),
        )
    }
    MtChipsFormField(
        "Платёж",
        LoanPaymentKind.entries,
        form.paymentKind,
        { set { copy(paymentKind = it) } },
        { if (it == LoanPaymentKind.ANNUITY) "Аннуитет" else "Дифференцированный" },
    )
    MtTextFormField(
        "Платёж вручную",
        form.manualPayment,
        { set { copy(manualPayment = it) } },
        Modifier.formField(formState, AccountField.PAYMENT),
        placeholder = "По графику",
        error = error(AccountField.PAYMENT),
        hint = listOfNotNull(form.paymentHint(today), loanTotals(form)).joinToString("\n").ifEmpty { null },
        keyboardType = KeyboardType.Decimal,
    )
}

/** A new loan with no balance typed is written with the debt of the loan, not the zero the empty field shows. */
private fun loanBalanceNote(form: AccountForm): String? {
    if (form.type != AccountType.LOAN || form.startBalance.isNotBlank()) return null
    val valid = form.copy(name = "-").validate() as? AccountFormResult.Valid ?: return null
    if (valid.loanPlan == null) return null
    val balance = formatAmount(Money(valid.input.startBalanceMinor, valid.input.currency), AmountSign.Auto)
    return "Запишется $balance на ${formatShortDate(valid.input.startDate)}"
}

/** «Платежей: 60 · переплата …» of the schedule the form would save; `null` while there is none. */
private fun loanTotals(form: AccountForm): String? {
    // The name has no say in the schedule.
    val valid = form.copy(name = "-").validate() as? AccountFormResult.Valid ?: return null
    val terms = valid.input.loanTerms ?: return null
    val plan = valid.loanPlan ?: return null
    val rows = (schedule(terms, plan) as? LoanSchedule.Rows)?.rows ?: return null
    val interest = formatAmount(Money(rows.sumOf { it.interestMinor }, valid.input.currency), AmountSign.None, wholeUnits = true)
    return "Платежей: ${rows.size} · переплата $interest"
}

/**
 * The issue month: a button over the whole width with no icon and no arrow, so that a month with a year is never cut.
 */
@Composable
private fun IssuedField(issued: YearMonth, onPick: (YearMonth) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val colors = MonetaTheme.colors
    val shape = RoundedCornerShape(6.dp)
    val text = RuDates.monthName(issued, 0)
    val pick = {
        mtLayerOpening()
        picking = true
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Выдан", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Box(
            Modifier
                .fillMaxWidth()
                .height(denseHeight(32.dp))
                .clip(shape)
                .background(colors.surfaceContainerLowest)
                .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.outlineVariant, shape)
                .onFocusChanged { focused = it.isFocused }
                .mtFormButton(pick)
                .clickable(role = Role.Button, onClick = pick)
                .semantics { contentDescription = "Выдан" }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                withCurrencyGlyphs(text),
                style = MonetaTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (picking) {
        RuDatePickerDialog(
            initial = LocalDate(issued.year, issued.month, 1),
            onPick = { onPick(YearMonth(it.year, it.month)); picking = false },
            onDismiss = { picking = false },
            confirmLabel = "Выбрать",
        )
    }
}
