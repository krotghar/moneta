package app.moneta.feature.operations.entry

import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.mapping.tagColorOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.tag.Tag
import app.moneta.core.rates.PrefillDirection
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.positionIn
import app.moneta.feature.operations.entry.logic.postedOn
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryGrid
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.CategorySuggestion
import app.moneta.feature.operations.entry.logic.ConversionText
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.EnvelopeLine
import app.moneta.feature.operations.entry.logic.EnvelopeSlot
import app.moneta.feature.operations.entry.logic.LiveBalance
import app.moneta.feature.operations.entry.logic.PrefillKey
import app.moneta.feature.operations.entry.logic.PrefillState
import app.moneta.feature.operations.entry.logic.SaveWay
import app.moneta.feature.operations.entry.logic.SourceLine
import app.moneta.feature.operations.entry.logic.TransferRate
import app.moneta.feature.operations.entry.logic.currencySheet
import app.moneta.feature.operations.entry.logic.recentCurrencies
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.feature.operations.entry.logic.EntryResult
import app.moneta.feature.operations.entry.logic.PostChange
import app.moneta.feature.operations.entry.logic.fromMinor
import app.moneta.feature.operations.entry.logic.payingAccount
import app.moneta.feature.operations.entry.logic.postChange
import app.moneta.feature.operations.picker.emptyTransferTitle
import kotlin.math.abs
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
    private const val NO_CATEGORY_ICON = "block"
    internal const val PICKER_SLOTS = 7

    fun ready(
        draft: EntryDraft,
        data: EntryData,
        isEdit: Boolean,
        dayConverted: Money?,
        today: LocalDate,
        keypadVisible: Boolean,
        prefill: PrefillState = PrefillState.Idle,
        accountsExpanded: Boolean = false,
        post: PostContext? = null,
        stored: Operation? = null,
        gridAmount: AmountExpression = draft.amount,
    ): EntryUiState.Ready {
        val from = data.accounts.firstOrNull { it.id == draft.accountId }
        val to = if (draft.kind == EntryKind.Transfer) data.accounts.firstOrNull { it.id == draft.toAccountId } else null
        val isFx = from != null && to != null && from.currency != to.currency
        val waits = SaveWay.of(draft.date, today, isEdit, post?.rule, stored?.postedOn).waits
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
        val balance = { account: Account ->
            if (post == null) LiveBalance.of(account.id, draft, data.accounts, data.balances, stored, today) else null
        }
        val foreignCurrency = PrefillKey.foreignCurrency(draft, from)
        val foreign = if (from != null && foreignCurrency != null) foreignAmount(draft, from, foreignCurrency, prefill, today, balance(from)) else null
        val hasChip = from != null && (from.type == AccountType.CARD || foreignCurrency != null) && draft.kind != EntryKind.Transfer
        val categoryId = if (mode == CategoryMode.None) null else draft.categoryId
        // The row goes to the field of the budget account: the account amount of a purchase in another currency, the
        // receiving field of a transfer into the budget between currencies, otherwise the first field.
        val envelopeSlot = when {
            foreignCurrency != null -> EnvelopeSlot.Account
            isFx && from?.inBudget != true -> EnvelopeSlot.To
            else -> EnvelopeSlot.From
        }
        val envelopeSpec = if (post == null) {
            EnvelopeLine.spec(EnvelopeLine.targetOf(draft.kind, from, to, categoryId, data.categories), draft.date, data.categories, today, envelopeSlot)
        } else {
            null
        }

        return EntryUiState.Ready(
            isEdit = isEdit,
            title = when {
                post != null && post.rule.isOneTime && draft.date > today -> PLANNED_TITLE
                post != null -> POST_TITLE
                isEdit -> "Изменить операцию"
                else -> "Новая операция"
            },
            date = draft.date,
            dateChip = RuDates.dateChip(draft.date, today),
            lastDay = today.takeIf { stored?.postedOn != null },
            kind = draft.kind,
            kindIndex = draft.kind.ordinal,
            isFx = isFx,
            from = foreign?.original ?: fromField(draft, from, isFx, from?.let(balance)).let { field ->
                if (post == null) field else withRule(field, draft, data, post.rule, showHint = !isFx)
            },
            to = to?.takeIf { isFx }?.let { toField(draft.toAmount, it, balance(it)) },
            focused = if (isFx || foreign != null) draft.focusedField else AmountSlot.From,
            keypadVisible = keypadVisible,
            fromAccounts = rowAccounts.map { chip(it, it.id == draft.accountId) },
            toAccounts = ordered.map { chip(it, it.id == draft.toAccountId) },
            fromAccountName = from?.name.orEmpty(),
            toAccountName = to?.name.orEmpty(),
            fromBalance = from?.takeIf { draft.kind == EntryKind.Transfer && !isFx }?.let(balance)?.let(::balanceUi),
            toBalance = to?.takeIf { !isFx }?.let(balance)?.let(::balanceUi),
            rateText = if (isFx && fromMoney != null && toMoney != null) TransferRate.text(fromMoney, toMoney)?.plus(TransferRate.SUFFIX) else null,
            dayHint = if (isFx) TransferRate.dayHint(toMoney, dayConverted) else null,
            categoryMode = mode,
            categoryItems = categoryItems(draft, data, mode, gridAmount, from, today),
            selectedCategoryKey = selectedKey(draft, mode),
            refundNote = refundNote(draft, data, mode),
            selectedCategoryId = categoryId,
            showPayee = draft.kind == EntryKind.Expense,
            payeeName = data.payees.firstOrNull { it.id == draft.payeeId }?.name.orEmpty(),
            hasPayee = draft.payeeId != null,
            showTags = TAGS_ON_ENTRY && !waits,
            futureNote = SaveWay.FUTURE_NOTE.takeIf { waits },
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
            post = post?.let { postUi(it, draft, data, mode) },
            envelopeSpec = envelopeSpec,
        ).withCaret(draft)
    }

    private fun EntryUiState.Ready.withCaret(draft: EntryDraft): EntryUiState.Ready {
        val amount = draft.amountOf(focused)
        val position = draft.caret.positionIn(focused, amount) ?: return this
        fun AmountFieldUi.placed() = copy(caret = amount.fieldPosition(value, position))
        return if (focused == AmountSlot.From) {
            copy(from = from.placed(), foreign = foreign?.let { it.copy(original = it.original.placed()) })
        } else {
            copy(to = to?.placed(), foreign = foreign?.let { it.copy(account = it.account.placed()) })
        }
    }

    private const val POST_TITLE = "Провести"
    private const val PLANNED_TITLE = "Запланированная операция"
    private const val PLANNED_BADGE = "Запланированная"

    private fun ruleAmount(rule: RecurringOperation, data: EntryData): Money? {
        val account = data.accounts.firstOrNull { it.id == payingAccount(rule.details) } ?: return null
        return fromMinor(rule.details)?.let { Money(it, account.currency) }
    }

    /** «по правилу 12 000 ֏» in place of the balance, and «Больше, чем по правилу, на N» under the value. */
    private fun withRule(field: AmountFieldUi, draft: EntryDraft, data: EntryData, rule: RecurringOperation, showHint: Boolean): AmountFieldUi {
        val ruleMoney = ruleAmount(rule, data) ?: return field
        val change = postChange(draft, data.accounts, rule) as? PostChange.Differs
        val delta = change?.delta?.takeIf { showHint && it.amountMinor != 0L }
        val hint = delta?.let {
            val direction = if (it.amountMinor > 0) "Больше" else "Меньше"
            "$direction, чем по правилу, на ${formatAmount(Money(abs(it.amountMinor), it.currency), AmountSign.None)}"
        }
        return field.copy(labelEnd = "по правилу ${formatAmount(ruleMoney, AmountSign.None)}", hint = hint)
    }

    private fun postUi(post: PostContext, draft: EntryDraft, data: EntryData, mode: CategoryMode): PostUi {
        val rule = post.rule
        val category = data.categories.firstOrNull { it.id == rule.details.categoryId() }
        val badge = category?.name ?: rule.comment?.takeIf { it.isNotBlank() } ?: when {
            rule.isOneTime -> PLANNED_BADGE
            mode == CategoryMode.Income -> "Доход"
            else -> "Регулярная"
        }
        val change = postChange(draft, data.accounts, rule)
        val ruleMoney = ruleAmount(rule, data)
        val typed = (draft.toInput(data.accounts) as? EntryResult.Valid)?.input?.details?.let(::fromMinor)
        val subtitle = when {
            ruleMoney == null -> ""
            post.rememberAmount && typed != null -> "вкл. — следующие будут на ${formatAmount(Money(typed, ruleMoney.currency), AmountSign.None)}"
            else -> "выкл. — правило остаётся с ${formatAmount(ruleMoney, AmountSign.None)}"
        }
        return PostUi(
            badge = badge,
            planText = "по плану ${RuDates.dayMonth(post.occurrenceDate)}, не проведена",
            switchVisible = change is PostChange.Differs && !rule.isOneTime,
            switchOn = post.rememberAmount,
            switchSubtitle = subtitle,
        )
    }

    private fun foreignAmount(
        draft: EntryDraft,
        account: Account,
        currency: CurrencyCode,
        prefill: PrefillState,
        today: LocalDate,
        balance: Money?,
    ): ForeignAmountUi {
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
            balance?.let(::balanceText) ?: if (income) "сверьте с выпиской" else "сверьте с SMS банка",
            if (draft.toAmount == AmountExpression()) "" else draft.toAmount.display,
            currencyLabel(account.currency),
            AmountFieldKind.Neutral,
            balance.isNegative(),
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

    private fun balanceText(balance: Money): String = "баланс ${formatAmount(balance, AmountSign.Auto)}"

    private fun Money?.isNegative(): Boolean = this != null && amountMinor < 0

    private fun balanceUi(balance: Money) = BalanceUi(balanceText(balance), balance.isNegative())

    private fun fromField(draft: EntryDraft, from: Account?, isFx: Boolean, balance: Money?): AmountFieldUi {
        val text = balance?.let(::balanceText)
        val negative = balance.isNegative()
        val currency = from?.let(::currencyLabel).orEmpty()
        val display = draft.amount.display
        return when {
            isFx -> AmountFieldUi("Списать с", text, display, currency, AmountFieldKind.Neutral, negative)
            draft.kind == EntryKind.Expense -> AmountFieldUi("Сумма расхода", text, display, currency, AmountFieldKind.Expense, negative)
            draft.kind == EntryKind.Income -> AmountFieldUi(
                "Сумма дохода",
                text,
                if (draft.amount == AmountExpression()) display else "+$display",
                currency,
                AmountFieldKind.Income,
                negative,
            )
            else -> AmountFieldUi("Сумма перевода", "одна валюта — одна сумма", display, currency, AmountFieldKind.Neutral)
        }
    }

    private fun toField(amount: AmountExpression, to: Account, balance: Money?) =
        AmountFieldUi("Зачислить на", balance?.let(::balanceText) ?: to.currency.value, amount.display, currencyLabel(to), AmountFieldKind.Neutral, balance.isNegative())

    private fun selectedKey(draft: EntryDraft, mode: CategoryMode): String? = when {
        mode == CategoryMode.None -> null
        draft.categoryId != null -> draft.categoryId.value.toString()
        mode == CategoryMode.TransferOptional -> NO_CATEGORY_KEY
        else -> null
    }

    internal fun gridCategories(
        draft: EntryDraft,
        data: EntryData,
        mode: CategoryMode,
        gridAmount: AmountExpression,
        from: Account?,
        today: LocalDate,
    ): List<Category> {
        if (mode == CategoryMode.None) return emptyList()
        val optional = mode == CategoryMode.TransferOptional
        val slots = if (optional) PICKER_SLOTS - 1 else PICKER_SLOTS
        val ranked = EntryDefaults.rankCategories(data.categories, data.operations, CategoryRule.allowedKinds(mode))
        val selected = draft.categoryId?.let { id -> data.categories.firstOrNull { it.id == id } }
        if (draft.categoryOrder != null && !optional) {
            return CategoryGrid.pinned(ranked, draft.categoryOrder, selected, slots)
        }
        val likely = if (optional || from == null) {
            emptyList()
        } else {
            val typedCurrency = draft.currency ?: from.currency
            val minor = (gridAmount.evaluate(CurrencyMinorUnits.of(typedCurrency)) as? AmountResult.Value)?.minor
            if (minor == null) emptyList() else CategorySuggestion.likely(minor, typedCurrency, from, mode, data.operations, data.categories, today)
        }
        return CategoryGrid.order(ranked, likely, selected, slots)
    }

    private fun categoryItems(
        draft: EntryDraft,
        data: EntryData,
        mode: CategoryMode,
        gridAmount: AmountExpression,
        from: Account?,
        today: LocalDate,
    ): List<CategoryPickerItem> {
        if (mode == CategoryMode.None) return emptyList()
        val byId = data.categories.associateBy { it.id }
        val items = gridCategories(draft, data, mode, gridAmount, from, today).map { item(it, byId) }
        if (mode != CategoryMode.TransferOptional) return items
        val title = emptyTransferTitle(data.accounts.firstOrNull { it.id == draft.toAccountId })
        return listOf(CategoryPickerItem(NO_CATEGORY_KEY, title, NO_CATEGORY_ICON, CategoryColor.Graphite)) + items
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
