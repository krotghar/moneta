package app.moneytracker.feature.operations.entry

import app.moneytracker.core.designsystem.component.AmountFieldKind
import app.moneytracker.core.designsystem.component.CategoryPickerItem
import app.moneytracker.core.designsystem.component.TagLabel
import app.moneytracker.core.designsystem.component.iconName
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.RuDates
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.mapping.categoryVisualOf
import app.moneytracker.core.designsystem.mapping.tagColorOf
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.rates.PrefillDirection
import app.moneytracker.feature.operations.entry.logic.AmountExpression
import app.moneytracker.feature.operations.entry.logic.AmountResult
import app.moneytracker.feature.operations.entry.logic.AmountSlot
import app.moneytracker.feature.operations.entry.logic.CategoryMode
import app.moneytracker.feature.operations.entry.logic.CategoryRule
import app.moneytracker.feature.operations.entry.logic.ConversionText
import app.moneytracker.feature.operations.entry.logic.EntryDefaults
import app.moneytracker.feature.operations.entry.logic.EntryDraft
import app.moneytracker.feature.operations.entry.logic.EntryKind
import app.moneytracker.feature.operations.entry.logic.PrefillKey
import app.moneytracker.feature.operations.entry.logic.PrefillState
import app.moneytracker.feature.operations.entry.logic.SourceLine
import app.moneytracker.feature.operations.entry.logic.TransferRate
import app.moneytracker.feature.operations.entry.logic.currencySheet
import app.moneytracker.feature.operations.entry.logic.recentCurrencies
import kotlinx.datetime.LocalDate

/** Everything the entry screen reads from the repositories. */
internal data class EntryData(
    val accounts: List<Account>,
    val operations: List<Operation>,
    val categories: List<Category>,
    val payees: List<Payee>,
    val tags: List<Tag>,
    val balances: Map<AccountId, Money>,
)

internal object EntryUiMapper {

    const val NO_CATEGORY_KEY = "none"
    private const val NO_CATEGORY_NAME = "Без категории"
    private const val NO_CATEGORY_ICON = "block"
    private const val PICKER_SLOTS = 7

    fun ready(
        draft: EntryDraft,
        data: EntryData,
        isEdit: Boolean,
        dayConverted: Money?,
        today: LocalDate,
        keypadVisible: Boolean,
        prefill: PrefillState = PrefillState.Idle,
        accountsExpanded: Boolean = false,
    ): EntryUiState.Ready {
        val from = data.accounts.firstOrNull { it.id == draft.accountId }
        val to = if (draft.kind == EntryKind.Transfer) data.accounts.firstOrNull { it.id == draft.toAccountId } else null
        val isFx = from != null && to != null && from.currency != to.currency
        val mode = CategoryRule.modeFor(draft.kind, from, to)
        val keep = setOfNotNull(draft.accountId, draft.toAccountId)
        val ordered = EntryDefaults.orderedAccounts(data.accounts, data.operations, keep)
        val budgetOnly = draft.kind != EntryKind.Transfer && !accountsExpanded && ordered.any { it.inBudget } && ordered.any { !it.inBudget }
        val rowAccounts = when {
            budgetOnly -> ordered.filter { it.inBudget || it.id == draft.accountId }
            draft.kind == EntryKind.Transfer -> ordered
            else -> ordered.sortedBy { !it.inBudget }
        }
        val showMoreAccounts = budgetOnly && ordered.any { !it.inBudget && it.id != draft.accountId }
        val fromMinorDigits = from?.let { CurrencyMinorUnits.of(it.currency) } ?: 0
        val toMinorDigits = to?.let { CurrencyMinorUnits.of(it.currency) } ?: 0
        val toMoney = to?.let { (draft.toAmount.evaluate(toMinorDigits) as? AmountResult.Value)?.let { v -> Money(v.minor, to.currency) } }
        val fromMoney = from?.let { (draft.amount.evaluate(fromMinorDigits) as? AmountResult.Value)?.let { v -> Money(v.minor, from.currency) } }
        val foreignCurrency = PrefillKey.foreignCurrency(draft, from)
        val foreign = if (from != null && foreignCurrency != null) foreignAmount(draft, from, foreignCurrency, prefill, today) else null
        val hasChip = from != null && from.type == AccountType.CARD && draft.kind != EntryKind.Transfer

        return EntryUiState.Ready(
            isEdit = isEdit,
            title = if (isEdit) "Изменить операцию" else "Новая операция",
            date = draft.date,
            dateChip = RuDates.dateChip(draft.date, today),
            kind = draft.kind,
            kindIndex = draft.kind.ordinal,
            isFx = isFx,
            from = foreign?.original ?: fromField(draft, from, isFx, data.balances),
            to = to?.takeIf { isFx }?.let { toField(draft.toAmount, it) },
            focused = if (isFx || foreign != null) draft.focusedField else AmountSlot.From,
            keypadVisible = keypadVisible,
            fromAccounts = rowAccounts.map { chip(it, it.id == draft.accountId) },
            toAccounts = ordered.map { chip(it, it.id == draft.toAccountId) },
            fromAccountName = from?.name.orEmpty(),
            toAccountName = to?.name.orEmpty(),
            rateText = if (isFx && fromMoney != null && toMoney != null) TransferRate.text(fromMoney, toMoney)?.plus(TransferRate.SUFFIX) else null,
            dayHint = if (isFx) TransferRate.dayHint(toMoney, dayConverted) else null,
            categoryMode = mode,
            categoryItems = categoryItems(draft, data, mode),
            selectedCategoryKey = selectedKey(draft, mode),
            refundNote = refundNote(draft, data, mode),
            selectedCategoryId = if (mode == CategoryMode.None) null else draft.categoryId,
            showPayee = draft.kind == EntryKind.Expense,
            payeeName = data.payees.firstOrNull { it.id == draft.payeeId }?.name.orEmpty(),
            hasPayee = draft.payeeId != null,
            showTags = TAGS_ON_ENTRY,
            tagIds = draft.tagIds,
            tagLabels = data.tags.filter { it.id in draft.tagIds }.map { TagLabel(it.name, tagColorOf(it.id)) },
            comment = draft.comment,
            showMoreAccounts = showMoreAccounts,
            currencyChip = if (hasChip) CurrencyChipUi(currencyLabel(draft.currency ?: requireNotNull(from).currency)) else null,
            foreign = foreign,
            currencySheet = if (hasChip) {
                requireNotNull(from)
                currencySheet(from.currency, recentCurrencies(data.operations, from.currency), draft.currency ?: from.currency)
            } else {
                emptyList()
            },
        )
    }

    private fun foreignAmount(draft: EntryDraft, account: Account, currency: CurrencyCode, prefill: PrefillState, today: LocalDate): ForeignAmountUi {
        val income = draft.kind == EntryKind.Income
        val originalDisplay = draft.amount.display
        val original = if (income) {
            AmountFieldUi(
                "Сумма дохода",
                null,
                if (draft.amount == AmountExpression()) originalDisplay else "+$originalDisplay",
                currencyLabel(currency),
                AmountFieldKind.Income,
            )
        } else {
            AmountFieldUi("Сумма в чеке", "на чеке, в валюте покупки", originalDisplay, currencyLabel(currency), AmountFieldKind.Expense)
        }
        val accountField = AmountFieldUi(
            if (income) "Придёт на счёт" else "Спишется со счёта",
            if (income) "сверьте с выпиской" else "сверьте с SMS банка",
            if (draft.toAmount == AmountExpression()) "" else draft.toAmount.display,
            currencyLabel(account.currency),
            AmountFieldKind.Neutral,
        )
        return ForeignAmountUi(original, accountField, sourceLine(draft, account, currency, prefill, today))
    }

    private fun sourceLine(draft: EntryDraft, account: Account, currency: CurrencyCode, prefill: PrefillState, today: LocalDate): SourceLine? {
        val originalMoney = (draft.amount.evaluate(CurrencyMinorUnits.of(currency)) as? AmountResult.Value)?.let { Money(it.minor, currency) }
        val accountMoney = (draft.toAmount.evaluate(CurrencyMinorUnits.of(account.currency)) as? AmountResult.Value)?.let { Money(it.minor, account.currency) }
        val key = PrefillKey.of(draft, account)
        val current = (prefill as? PrefillState.Keyed)?.takeIf { it.key == key }
        val ready = current as? PrefillState.Ready
        return when {
            draft.pristine -> {
                val source = draft.conversionSource ?: ConversionSource.MANUAL
                if (originalMoney != null && accountMoney != null) {
                    ConversionText.storedLine(originalMoney, accountMoney, source, draft.date, account.rateBank)
                } else {
                    null
                }
            }
            draft.accountAmountManual -> ConversionText.manualLine(ready?.prefill?.amount)
            key == null -> null
            ready != null -> {
                val direction = if (draft.kind == EntryKind.Income) PrefillDirection.INCOME else PrefillDirection.EXPENSE
                ConversionText.sourceLine(ready.prefill, key.original, account, draft.date, today, direction)
            }
            current is PrefillState.Missing -> ConversionText.missingRateLine(current.currency, current.date)
            current is PrefillState.Failed -> ConversionText.failedLine()
            else -> ConversionText.loadingLine()
        }
    }

    fun currencyLabel(account: Account): String = currencyLabel(account.currency)

    fun currencyLabel(currency: CurrencyCode): String {
        val symbol = currencySymbol(currency)
        return if (symbol == currency.value) symbol else "$symbol ${currency.value}"
    }

    private fun chip(account: Account, selected: Boolean) =
        AccountChipUi(account.id, account.name, account.type.iconName(), selected)

    private fun fromField(draft: EntryDraft, from: Account?, isFx: Boolean, balances: Map<AccountId, Money>): AmountFieldUi {
        val balance = from?.let { balances[it.id] }?.let { "баланс ${formatAmount(it, AmountSign.Auto)}" }
        val currency = from?.let(::currencyLabel).orEmpty()
        val display = draft.amount.display
        return when {
            isFx -> AmountFieldUi("Списать с", balance, display, currency, AmountFieldKind.Neutral)
            draft.kind == EntryKind.Expense -> AmountFieldUi("Сумма расхода", balance, display, currency, AmountFieldKind.Expense)
            draft.kind == EntryKind.Income -> AmountFieldUi(
                "Сумма дохода",
                balance,
                if (draft.amount == AmountExpression()) display else "+$display",
                currency,
                AmountFieldKind.Income,
            )
            else -> AmountFieldUi("Сумма перевода", "одна валюта — одна сумма", display, currency, AmountFieldKind.Neutral)
        }
    }

    private fun toField(amount: AmountExpression, to: Account) =
        AmountFieldUi("Зачислить на", to.currency.value, amount.display, currencyLabel(to), AmountFieldKind.Neutral)

    private fun selectedKey(draft: EntryDraft, mode: CategoryMode): String? = when {
        mode == CategoryMode.None -> null
        draft.categoryId != null -> draft.categoryId.value.toString()
        mode == CategoryMode.TransferOptional -> NO_CATEGORY_KEY
        else -> null
    }

    private fun categoryItems(draft: EntryDraft, data: EntryData, mode: CategoryMode): List<CategoryPickerItem> {
        if (mode == CategoryMode.None) return emptyList()
        val optional = mode == CategoryMode.TransferOptional
        val slots = if (optional) PICKER_SLOTS - 1 else PICKER_SLOTS
        val ranked = EntryDefaults.rankCategories(data.categories, data.operations, CategoryRule.allowedKinds(mode))
        val top = ranked.take(slots)
        val selected = draft.categoryId?.let { id -> data.categories.firstOrNull { it.id == id } }
        val shown = if (selected != null && top.none { it.id == selected.id }) listOf(selected) + top.take(slots - 1) else top
        val byId = data.categories.associateBy { it.id }
        val items = shown.map { item(it, byId) }
        return if (optional) listOf(CategoryPickerItem(NO_CATEGORY_KEY, NO_CATEGORY_NAME, NO_CATEGORY_ICON, CategoryColor.Graphite)) + items else items
    }

    /** An income on an expense category returns money to its envelope (P8). */
    private fun refundNote(draft: EntryDraft, data: EntryData, mode: CategoryMode): String? {
        if (mode != CategoryMode.Income) return null
        val category = data.categories.firstOrNull { it.id == draft.categoryId } ?: return null
        return if (category.kind == CategoryKind.EXPENSE) "Возврат — в конверт «${category.name}»" else null
    }

    private fun item(category: Category, byId: Map<CategoryId, Category>): CategoryPickerItem {
        val visual = categoryVisualOf(category, byId)
        return CategoryPickerItem(category.id.value.toString(), category.name, visual.icon, visual.color)
    }
}
