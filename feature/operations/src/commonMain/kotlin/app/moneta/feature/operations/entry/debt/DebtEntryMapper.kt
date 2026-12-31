package app.moneta.feature.operations.entry.debt

import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.debt.DebtBalance
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.isOneTime
import app.moneta.feature.operations.entry.AccountChipUi
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.EntryUiMapper
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.positionIn
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.entry.logic.SaveWay
import app.moneta.feature.operations.entry.logic.postedOn
import app.moneta.feature.operations.entry.logic.debtAmountDiffers
import kotlinx.datetime.LocalDate

/** Everything the debt screen reads from the repositories. */
internal data class DebtEntryData(
    val accounts: List<Account>,
    val operations: List<Operation>,
    val categories: List<Category>,
    val payees: List<Payee>,
)

/** The rule being posted, its planned date and the state of the switch «Новая сумма для следующих». */
internal data class DebtPostContext(val rule: RecurringOperation, val occurrenceDate: LocalDate, val rememberAmount: Boolean)

internal object DebtEntryMapper {

    private const val ENVELOPE_SLOTS = 2
    private const val NO_CATEGORY_NAME = Words.NO_CATEGORY
    private const val NO_CATEGORY_ICON = "block"
    const val FREE_NOTE = "Придёт в «Свободные для распределения»"

    /** The saldo of [personId] in [currency] over the debts of [data] except the operation [except] (the one being edited). */
    fun saldo(data: DebtEntryData, personId: PayeeId?, currency: CurrencyCode?, today: LocalDate, except: OperationId?): Long {
        return person(data, personId, today, except)?.saldoIn(currency) ?: 0
    }

    /** [personId] with the debts of [data] except the operation [except]; `null` — no debts with them. */
    fun person(data: DebtEntryData, personId: PayeeId?, today: LocalDate, except: OperationId?): DebtPerson? {
        if (personId == null) return null
        val debts = data.operations.filter { it.id != except }
        val currencies = data.accounts.associate { it.id to it.currency }
        return DebtLedger.people(debts, currencies, data.payees, today).firstOrNull { it.payeeId == personId }
    }

    private fun DebtPerson.saldoIn(currency: CurrencyCode?): Long = balances.firstOrNull { it.currency == currency }?.saldoMinor ?: 0

    /** Whose return it is: by the debt in [currency], or by the person's other debts when there is none in it. */
    fun iOwe(person: DebtPerson?, currency: CurrencyCode?): Boolean {
        val saldo = person?.saldoIn(currency) ?: 0
        return if (saldo != 0L) saldo < 0 else person?.userReturns == true
    }

    /** The open debts a return of one side is about: the user's own or the person's. */
    fun DebtPerson.debtsOf(iOwe: Boolean): List<DebtBalance> =
        balances.filter { if (iOwe) it.saldoMinor < 0 else it.saldoMinor > 0 }

    private fun otherCurrencyNote(person: DebtPerson?, currency: CurrencyCode?, iOwe: Boolean, accounts: List<Account>): String? {
        val returned = person?.debtsOf(iOwe).orEmpty()
        if (currency == null || returned.any { it.currency == currency }) return null
        val debt = returned.firstOrNull() ?: return null
        val fitting = accounts.filter { !it.archived && it.currency == debt.currency }
        val account = fitting.firstOrNull { it.inBudget } ?: fitting.firstOrNull()
        return DebtEntryTexts.otherCurrencyNote(debt.saldoMinor, debt.currency, account?.name)
    }

    fun ready(
        draft: DebtDraft,
        data: DebtEntryData,
        isEdit: Boolean,
        editId: OperationId?,
        firstPerson: PayeeId?,
        today: LocalDate,
        keypadVisible: Boolean,
        accountsExpanded: Boolean,
        post: DebtPostContext? = null,
    ): DebtEntryUiState.Ready {
        val account = data.accounts.firstOrNull { it.id == draft.accountId }
        val currency = account?.currency
        val person = person(data, draft.personId, today, editId)
        val saldo = person?.saldoIn(currency) ?: 0
        val iOwe = if (draft.kind == DebtEntryKind.RETURN) draft.iReturn else iOwe(person, currency)
        val direction = draft.kind.direction(iOwe)
        val digits = currency?.let { CurrencyMinorUnits.of(it) } ?: 2
        val typed = (draft.amount.evaluate(digits) as? AmountResult.Value)?.minor ?: 0
        val current = if (editId != null) saldo(data, draft.personId, currency, today, except = null) else saldo
        val field = amountField(draft, account, direction, iOwe, current)
        val hint = when {
            currency == null || draft.personId == null -> null
            editId != null -> if (typed > 0) DebtEntryTexts.editHint(saldo + if (direction == DebtDirection.GIVEN) typed else -typed, currency) else null
            else -> DebtEntryTexts.hint(draft.kind, saldo, typed, currency, iOwe)
        }
        val next = if (hint == null) null else {
            val before = if (editId != null) saldo else current
            before + if (direction == DebtDirection.GIVEN) typed else -typed
        }
        val footer = currency?.let { DebtEntryTexts.footer(current, next, it, hint, draft.kind, edit = editId != null) }
        val budget = account?.inBudget == true
        val (chips, more) = accountChips(draft, data, accountsExpanded)
        val postedOn = data.operations.firstOrNull { it.id == editId }?.postedOn
        return DebtEntryUiState.Ready(
            isEdit = isEdit,
            date = draft.date,
            dateChip = RuDates.dateChip(draft.date, today),
            lastDay = today.takeIf { postedOn != null },
            segments = listOf("Дал", "Взял", DebtEntryTexts.returnSegment(iOwe)),
            segmentIndex = draft.kind.ordinal,
            people = personChips(draft, data, firstPerson, today).let { chips -> if (post != null) chips.filter { it.selected } else chips },
            newPerson = draft.newPersonName?.takeIf { it.isNotBlank() },
            amount = field,
            hint = hint,
            footer = footer,
            otherCurrencyNote = if (draft.kind == DebtEntryKind.RETURN) otherCurrencyNote(person, currency, iOwe, data.accounts) else null,
            accounts = if (post != null) chips.filter { it.selected } else chips,
            showMoreAccounts = more && post == null,
            envelope = if (budget && direction == DebtDirection.GIVEN) envelope(draft, data) else null,
            freeNote = if (budget && direction == DebtDirection.RECEIVED) FREE_NOTE else null,
            keypadVisible = keypadVisible,
            comment = draft.comment.orEmpty(),
            futureNote = SaveWay.FUTURE_NOTE_DEBT.takeIf { SaveWay.of(draft.date, today, isEdit, post?.rule, postedOn).waits },
            post = post?.let { postUi(it, typed, currency) },
        )
    }

    private fun postUi(post: DebtPostContext, typedMinor: Long, currency: CurrencyCode?): DebtPostUi {
        val debt = post.rule.details as OperationDetails.Debt
        val ruleCurrency = currency ?: return DebtPostUi("по плану ${RuDates.dayMonth(post.occurrenceDate)}, не проведена", false, post.rememberAmount, "")
        val differs = debtAmountDiffers(post.rule, typedMinor) && !post.rule.isOneTime
        val subtitle = if (post.rememberAmount && typedMinor > 0) {
            "вкл. — следующие будут на ${money(typedMinor, ruleCurrency)}"
        } else {
            "выкл. — правило остаётся с ${money(debt.amountMinor, ruleCurrency)}"
        }
        return DebtPostUi("по плану ${RuDates.dayMonth(post.occurrenceDate)}, не проведена", differs, post.rememberAmount, subtitle)
    }

    private fun money(minor: Long, currency: CurrencyCode): String = formatAmount(Money(minor, currency), AmountSign.None)

    private fun amountField(draft: DebtDraft, account: Account?, direction: DebtDirection, iOwe: Boolean, saldo: Long): AmountFieldUi {
        val display = draft.amount.display
        val given = direction == DebtDirection.GIVEN
        val value = if (!given && draft.amount != AmountExpression()) "+$display" else display
        return AmountFieldUi(
            label = DebtEntryTexts.fieldLabel(draft.kind, iOwe),
            labelEnd = account?.let { DebtEntryTexts.meta(saldo, it.currency) },
            value = value,
            caret = draft.amount.fieldPosition(value, draft.caret.positionIn(AmountSlot.From, draft.amount)),
            currency = account?.let(EntryUiMapper::currencyLabel).orEmpty(),
            kind = if (given) AmountFieldKind.Expense else AmountFieldKind.Income,
        )
    }

    private fun personChips(draft: DebtDraft, data: DebtEntryData, firstPerson: PayeeId?, today: LocalDate): List<PersonChipUi> {
        val currencies = data.accounts.associate { it.id to it.currency }
        val known = DebtLedger.people(data.operations, currencies, data.payees, today).map { it.payeeId to it.name }
        val names = data.payees.associate { it.id to it.name }
        val extra = listOfNotNull(firstPerson, draft.personId)
            .distinct()
            .filter { id -> known.none { it.first == id } }
            .mapNotNull { id -> names[id]?.let { id to it } }
        val ordered = (extra + known).sortedByDescending { it.first == firstPerson }
        return ordered.map { (id, name) -> PersonChipUi(id, name, selected = id == draft.personId) }
    }

    private fun accountChips(draft: DebtDraft, data: DebtEntryData, expanded: Boolean): Pair<List<AccountChipUi>, Boolean> {
        val ordered = EntryDefaults.orderedAccounts(data.accounts, data.operations, setOfNotNull(draft.accountId))
        val budgetOnly = !expanded && ordered.any { it.inBudget } && ordered.any { !it.inBudget }
        val row = if (budgetOnly) ordered.filter { it.inBudget || it.id == draft.accountId } else ordered.sortedBy { !it.inBudget }
        val more = budgetOnly && ordered.any { !it.inBudget && it.id != draft.accountId }
        return row.map { AccountChipUi(it.id, it.name, it.type.iconName(), it.id == draft.accountId) } to more
    }

    private fun envelope(draft: DebtDraft, data: DebtEntryData): DebtEnvelopeUi {
        val byId = data.categories.associateBy { it.id }
        val debtUsage = data.operations
            .mapNotNull { (it.details as? OperationDetails.Debt)?.takeIf { debt -> debt.direction == DebtDirection.GIVEN }?.categoryId }
            .groupingBy { it }.eachCount()
        val expenseUsage = data.operations
            .mapNotNull { (it.details as? OperationDetails.Expense)?.categoryId }
            .groupingBy { it }.eachCount()
        val kinds = setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
        val top = data.categories
            .filter { !it.isSystem && !it.archived && it.kind in kinds }
            .sortedWith(
                compareByDescending<Category> { debtUsage[it.id] ?: 0 }
                    .thenByDescending { expenseUsage[it.id] ?: 0 }
                    .thenBy { it.name.lowercase() },
            )
            .take(ENVELOPE_SLOTS)
        val selected = draft.categoryId?.let(byId::get)
        val shown = if (selected != null && top.none { it.id == selected.id }) listOf(selected) + top.take(ENVELOPE_SLOTS - 1) else top
        val items = listOf(CategoryPickerItem(EntryUiMapper.NO_CATEGORY_KEY, NO_CATEGORY_NAME, NO_CATEGORY_ICON, CategoryColor.Graphite)) +
            shown.map { category ->
                val visual = categoryVisualOf(category, byId)
                CategoryPickerItem(category.id.value.toString(), category.name, visual.icon, visual.color)
            }
        return DebtEnvelopeUi(items, draft.categoryId?.value?.toString() ?: EntryUiMapper.NO_CATEGORY_KEY, draft.categoryId)
    }
}
