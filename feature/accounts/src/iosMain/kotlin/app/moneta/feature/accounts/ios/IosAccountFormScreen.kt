package app.moneta.feature.accounts.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.FieldKeyboard
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.MenuRow
import app.moneta.core.designsystem.ios.SwitchRow
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.designsystem.mapping.FORM_BANKS
import app.moneta.core.designsystem.mapping.bankName
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.plan.effectivePaymentMinor
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.card.AccountCardUiState
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.editor.AccountDraft
import app.moneta.feature.accounts.editor.AccountEditorUiState
import app.moneta.feature.accounts.editor.AccountEditorViewModel
import app.moneta.feature.accounts.editor.AccountField
import app.moneta.feature.accounts.editor.GroupedAmountTransformation
import app.moneta.feature.accounts.editor.SaveResult
import app.moneta.feature.accounts.editor.field
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountFormResult
import app.moneta.feature.accounts.logic.PaymentChoice
import app.moneta.feature.accounts.logic.PayoffChoice
import app.moneta.feature.accounts.logic.approx
import app.moneta.feature.accounts.logic.fullDate
import app.moneta.feature.accounts.logic.typeLabel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf

/** What the form of an account asks of the native shell besides the common of the forms. */
interface IosAccountFormNavigator : IosFormNavigator {
    /** «Пересчитать бюджет прошлых месяцев?»; the answer «да» is [IosAccountFormScreen.saveRecounting]. */
    fun askRecount()

    /** «Удалить счёт»: an account with operations cannot be deleted, only hidden, unless it is [archived] already. */
    fun askDelete(hasOperations: Boolean, archived: Boolean)

    /** «Скрыть счёт»: asked when the form was changed, else done at once by [IosAccountFormScreen.hide]. */
    fun askHide()
}

private val types = listOf(AccountType.CASH, AccountType.CARD, AccountType.BANK_ACCOUNT, AccountType.DEPOSIT, AccountType.LOAN)

/** The same currencies as in the entry, the rates and the calculator. */
private val currencies = listOf("AMD", "USD", "EUR", "RUB", "GEL", "JPY", "KZT")

/** A form as it stands: what is typed over what was opened. */
private class OpenForm(val draft: AccountDraft, val initial: AccountForm, val today: LocalDate, val hasOperations: Boolean, val archived: Boolean) {
    /** As it would be written now. */
    fun form(): AccountForm = draft.value(initial).signed(initial)
}

/** «Новый счёт» and «Изменить счёт» of every type; [accountId] is `null` for a new one. */
class IosAccountFormScreen(koin: Koin, private val accountId: String?, private val navigator: IosAccountFormNavigator) : IosAccountsPage(sheet = true) {
    private val editor: AccountEditorViewModel? = if (accountId == null) keep("editor", koin.get()) else null
    private val card: AccountCardViewModel? = accountId?.let { id -> keep("card", koin.get { parametersOf(accountId(id)) }) }
    private var saving by mutableStateOf(false)

    init {
        scope.launch { (editor?.messages ?: card!!.messages).collect(navigator::showMessage) }
        scope.launch {
            (editor?.saveResults ?: card!!.saveResults).collect { result ->
                saving = false
                if (result is SaveResult.Saved) {
                    Haptics.success()
                    navigator.close()
                }
            }
        }
        if (card != null) {
            scope.launch {
                var shown = false
                card.state.first { state ->
                    val hidden = state is AccountCardUiState.Content && state.account.archived
                    val goes = state == AccountCardUiState.NotFound || shown && hidden
                    if (state is AccountCardUiState.Content && !hidden) shown = true
                    goes
                }
                navigator.close()
            }
        }
    }

    private fun opened(cardState: AccountCardUiState?, editorState: AccountEditorUiState?): OpenForm? = when {
        editorState is AccountEditorUiState.Ready -> OpenForm(editor!!.draft, editorState.initial, editorState.today, hasOperations = false, archived = false)
        cardState is AccountCardUiState.Content -> OpenForm(card!!.draft, cardState.form, cardState.today, cardState.hasOperations, cardState.account.archived)
        else -> null
    }

    private fun opened() = opened(card?.state?.value, editor?.state?.value)

    /** ✓ of the bar. */
    fun save() {
        val open = opened() ?: return
        val form = open.form()
        if (card != null && open.hasOperations && form.budgetOn() != open.initial.budgetOn()) navigator.askRecount() else write(form)
    }

    fun saveRecounting() {
        opened()?.let { write(it.form()) }
    }

    private fun write(form: AccountForm) {
        if (saving) return
        saving = true
        if (card != null) card.saveInCard(form) else editor!!.saveInCard(form)
    }

    fun delete() {
        card?.delete()
    }

    /** The form goes once it is written: a refusal is said over it. */
    fun hide() {
        card?.setArchivedInCard(true)
    }

    @Composable
    override fun Content() {
        val open = opened(card?.state?.collectAsState()?.value, editor?.state?.collectAsState()?.value) ?: return
        val form = open.form()
        val bar = IosFormBar(
            title = if (accountId == null) "Новый счёт" else "Изменить счёт",
            canSave = form.validate() is AccountFormResult.Valid && open.draft.refusal(form, wide = true) == null,
            edited = open.draft.dirty(open.initial),
            saving = saving,
        )
        LaunchedEffect(bar) { navigator.showForm(bar) }
        Fields(open, form)
    }

    @Composable
    private fun Fields(open: OpenForm, form: AccountForm) {
        // Over what is typed now, not over the form of the last frame: two fields may change before the next one.
        fun set(change: AccountForm.() -> AccountForm) = open.draft.edit(open.draft.value(open.initial).change(), open.initial)
        val wrong = (form.validate() as? AccountFormResult.Invalid)?.errors.orEmpty().mapNotNull { it.field }.toSet()
        fun date(title: String, value: LocalDate?, from: LocalDate? = null, clear: String? = null, onPick: (LocalDate?) -> Unit) {
            val shown = value ?: maxOf(open.today, from ?: open.today)
            navigator.openDate(
                IosDateRequest(title, shown.year, shown.month.ordinal + 1, shown.day, from?.toString(), clear) { onPick(it?.let { day -> LocalDate(day.year, day.month, day.day) }) },
            )
        }
        FormColumn(link) {
            FormGroup(
                { FieldRow("Название", form.name, { set { copy(name = it) } }, takesFocus = accountId == null) },
                { MenuRow("Тип", typeLabel(form.type), types.map { kind -> MenuChoice(typeLabel(kind), kind == form.type) { set { copy(type = kind) } } }) },
                {
                    if (open.hasOperations) {
                        ValueRow("Валюта", form.currency)
                    } else {
                        MenuRow("Валюта", form.currency, (currencies + form.currency).distinct().map { code -> MenuChoice(code, code == form.currency) { set { copy(currency = code) } } })
                    }
                },
                { Balance(form, open.initial, wrong, ::set) },
                { ValueRow("Дата начала", RuDates.dateChip(form.startDate, open.today), { date("Дата начала", form.startDate) { day -> day?.let { set { copy(startDate = it) } } } }) },
            )
            when (form.type) {
                AccountType.DEPOSIT -> Deposit(form, wrong, ::set) { title, value, from, clear, pick -> date(title, value, from, clear, pick) }
                AccountType.LOAN -> Loan(form, wrong, open.today, ::set) { title, value, pick -> date(title, value, onPick = pick) }
                AccountType.CARD -> Bank(form, ::set)
                else -> Unit
            }
            val budgetOn = form.budgetOn()
            FormGroup(
                { SwitchRow("Учитывать в бюджете", budgetOn) { set { copy(inBudget = it) } } },
                // It says nothing about an account of the budget.
                if (budgetOn) null else ({ SwitchRow("Учитывать в сбережениях", form.savingsOn()) { set { copy(countInSavings = it) } } }),
            )
            if (card != null) {
                FormGroup(
                    {
                        if (open.archived) {
                            ActionRow("Вернуть счёт") { card.setArchivedInCard(false) }
                        } else {
                            ActionRow("Скрыть счёт") { if (open.draft.dirty(open.initial)) navigator.askHide() else hide() }
                        }
                    },
                    { ActionRow("Удалить счёт", destructive = true) { navigator.askDelete(open.hasOperations, open.archived) } },
                )
            }
        }
    }

    @Composable
    private fun Balance(form: AccountForm, initial: AccountForm, wrong: Set<String>, set: (AccountForm.() -> AccountForm) -> Unit) {
        val owes = form.owes(initial)
        // A saved balance comes with its zeros: «5000,00».
        val text = if (form.startBalance == initial.startBalance) form.startBalance.removeSuffix(",00") else form.startBalance
        FieldRow(
            if (owes) "Долг на начало" else "Начальный остаток",
            if (owes) text.removePrefix("-") else text,
            { typed -> set { copy(startBalance = typed.replace('\u2212', '-')) } },
            placeholder = (if (owes) newDebt(form) else null) ?: "0",
            // An overdraft starts below zero: the plain keypad of digits has no minus.
            keyboard = if (owes) FieldKeyboard.Decimal else FieldKeyboard.Signed,
            transformation = GroupedAmountTransformation,
            wrong = AccountField.BALANCE in wrong,
        )
    }

    @Composable
    private fun Bank(form: AccountForm, set: (AccountForm.() -> AccountForm) -> Unit) {
        val cba = "ЦБ Армении"
        val banks = listOf(MenuChoice(cba, form.rateBank == null) { set { copy(rateBank = null) } }) +
            (FORM_BANKS + listOfNotNull(form.rateBank)).distinct().map { bank -> MenuChoice(bankName(bank), bank == form.rateBank) { set { copy(rateBank = bank) } } }
        val systems = listOf(PaymentChoice.Visa, PaymentChoice.Mastercard, PaymentChoice.Other)
        FormGroup(
            { MenuRow("Курс банка", form.rateBank?.let(::bankName) ?: cba, banks) },
            { MenuRow("Платёжная система", name(form.paymentChoice), systems.map { MenuChoice(name(it), it == form.paymentChoice) { set { copy(paymentChoice = it) } } }) },
            title = "Покупки в валюте",
        )
    }

    private fun name(system: PaymentChoice): String = when (system) {
        PaymentChoice.None -> "Не выбрана"
        PaymentChoice.Other -> "Другая"
        PaymentChoice.Visa, PaymentChoice.Mastercard -> system.name
    }

    @Composable
    private fun Deposit(
        form: AccountForm,
        wrong: Set<String>,
        set: (AccountForm.() -> AccountForm) -> Unit,
        date: (String, LocalDate?, LocalDate?, String?, (LocalDate?) -> Unit) -> Unit,
    ) {
        FormGroup(
            { Rate(form, wrong, set) },
            { ValueRow("Открыт", fullDate(form.depositOpen), { date("Открыт", form.depositOpen, null, null) { day -> day?.let { set { copy(depositOpen = it) } } } }) },
            { MenuRow("Проценты", name(form.payoff), PayoffChoice.entries.map { MenuChoice(name(it), it == form.payoff) { set { copy(payoff = it) } } }) },
            if (form.payoff == PayoffChoice.AtEnd) {
                null
            } else {
                {
                    MenuRow(
                        "Куда приходят",
                        if (form.capitalize) "на этот вклад" else "на другой счёт",
                        listOf(
                            MenuChoice("на этот вклад", form.capitalize) { set { copy(capitalize = true) } },
                            MenuChoice("на другой счёт", !form.capitalize) { set { copy(capitalize = false) } },
                        ),
                    )
                }
            },
            {
                val bad = AccountField.DEPOSIT_END in wrong
                ValueRow(
                    "Срок",
                    form.depositEnd?.let { "до ${fullDate(it)}" } ?: NO_TERM,
                    { date("Срок", form.depositEnd, LocalDate.fromEpochDays(form.depositOpen.toEpochDays() + 1), NO_TERM) { day -> set { copy(depositEnd = day) } } },
                    valueColor = if (bad) IosTheme.colors.red else IosTheme.colors.secondary,
                )
            },
            title = "Вклад",
        )
    }

    private fun name(payoff: PayoffChoice): String = when (payoff) {
        PayoffChoice.Monthly -> "каждый месяц"
        PayoffChoice.Quarterly -> "каждый квартал"
        PayoffChoice.Yearly -> "каждый год"
        PayoffChoice.AtEnd -> "в конце срока"
    }

    @Composable
    private fun Rate(form: AccountForm, wrong: Set<String>, set: (AccountForm.() -> AccountForm) -> Unit) =
        FieldRow("Ставка, %", form.rate, { set { copy(rate = it) } }, placeholder = "0", keyboard = FieldKeyboard.Decimal, wrong = AccountField.RATE in wrong)

    @Composable
    private fun Loan(
        form: AccountForm,
        wrong: Set<String>,
        today: LocalDate,
        set: (AccountForm.() -> AccountForm) -> Unit,
        date: (String, LocalDate?, (LocalDate?) -> Unit) -> Unit,
    ) {
        FormGroup(
            {
                FieldRow(
                    "Сумма кредита", form.loanAmount, { set { copy(loanAmount = it) } }, placeholder = "0",
                    keyboard = FieldKeyboard.Decimal, transformation = GroupedAmountTransformation, wrong = AccountField.LOAN_AMOUNT in wrong,
                )
            },
            { Rate(form, wrong, set) },
            {
                FieldRow(
                    "Срок, месяцев", form.termMonths, { set { copy(termMonths = it) } }, placeholder = "0",
                    keyboard = FieldKeyboard.Number, wrong = AccountField.TERM in wrong,
                )
            },
            {
                val month = RuDates.monthName(form.issued, today.year).lowercase()
                ValueRow("Выдан", month, {
                    val day = LocalDate(form.issued.year, form.issued.month, form.payDay)
                    date("Выдан", day) { picked -> picked?.let { set { copy(issued = YearMonth(it.year, it.month)) } } }
                })
            },
            {
                val days = (1..AccountForm.MAX_PAY_DAY).map { day -> MenuChoice("$day-го", day == form.payDay) { set { copy(payDay = day) } } }
                MenuRow("День платежа", "${form.payDay}-го", days)
            },
            {
                MenuRow(
                    "Платёж", name(form.paymentKind),
                    LoanPaymentKind.entries.map { kind -> MenuChoice(name(kind), kind == form.paymentKind) { set { copy(paymentKind = kind) } } },
                )
            },
            {
                FieldRow(
                    "Платёж в месяц", form.manualPayment, { set { copy(manualPayment = it) } }, placeholder = payment(form, today) ?: "по графику",
                    keyboard = FieldKeyboard.Decimal, transformation = GroupedAmountTransformation, wrong = AccountField.PAYMENT in wrong,
                )
            },
            title = "Кредит",
        )
    }

    private fun name(kind: LoanPaymentKind) = if (kind == LoanPaymentKind.ANNUITY) "аннуитет" else "дифференцированный"

    private companion object {
        const val NO_TERM = "без срока"
    }
}

/** The balance of a loan is typed as what is owed; an account saved with money on it keeps its balance. */
internal fun AccountForm.owes(initial: AccountForm): Boolean =
    type == AccountType.LOAN && (initial.baseline == null || initial.startBalance.startsWith("-") || !initial.startBalance.hasValue())

/** The form as it is written: what is owed gets its minus. In the draft the number stands as typed, whatever the type. */
internal fun AccountForm.signed(initial: AccountForm): AccountForm =
    if (owes(initial) && startBalance.hasValue() && !startBalance.startsWith("-")) copy(startBalance = "-$startBalance") else this

private fun String.hasValue() = any { it in '1'..'9' }

/** The name has no say in the plan of a loan. */
private fun planOf(form: AccountForm): AccountFormResult.Valid? = form.copy(name = "-").validate() as? AccountFormResult.Valid

/** A new loan with no balance typed is written with the whole of the loan. */
private fun newDebt(form: AccountForm): String? {
    val input = planOf(form)?.takeIf { it.loanPlan != null && it.input.startBalanceMinor < 0 }?.input ?: return null
    return amount(-input.startBalanceMinor, input.currency)
}

/** The payment by the schedule, about. */
private fun payment(form: AccountForm, today: LocalDate): String? {
    val valid = planOf(form.copy(manualPayment = "")) ?: return null
    val minor = effectivePaymentMinor(valid.input.loanTerms ?: return null, valid.loanPlan ?: return null, today) ?: return null
    return "≈\u00A0${amount(approx(minor, valid.input.currency).amountMinor, valid.input.currency)}"
}

private fun amount(minor: Long, currency: CurrencyCode) = formatAmount(Money(minor, currency), AmountSign.None)
