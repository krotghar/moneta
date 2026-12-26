package app.moneta.feature.operations.entry

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.BankRateType
import app.moneta.core.rates.Prefill
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.PrefillKey
import app.moneta.feature.operations.entry.logic.PrefillState
import app.moneta.feature.operations.entry.logic.SaveWay
import app.moneta.feature.operations.entry.logic.SourceLine
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.BudgetTarget
import app.moneta.feature.operations.entry.logic.EnvelopeLineUi
import app.moneta.feature.operations.entry.logic.EnvelopeSlot
import app.moneta.feature.operations.entry.logic.EnvelopeSpec
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val date = LocalDate(2026, 11, 30)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val foodId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val salaryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), date, null, null, meta)
private val food = Category(foodId, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val salary = Category(salaryId, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, meta)
private val foodWithIcon = food.copy(icon = "restaurant")
private val bareSub = Category(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000023")), foodId, "Sub", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val ownIconSub = bareSub.copy(icon = "local_cafe")
private val data = EntryData(listOf(card), emptyList(), listOf(food, salary), emptyList(), emptyList(), emptyMap())
private val USD = CurrencyCode("USD")
private val cashId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val cash = Account(cashId, "Cash", AccountType.CASH, AMD, true, false, Money(0, AMD), date, null, null, meta)
private val cashData = data.copy(accounts = listOf(card, cash))
private val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val deposit = Account(depositId, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), date, null, null, meta)
private val mixedData = data.copy(accounts = listOf(card, deposit))
private val offBudgetCard = card.copy(inBudget = false)
private val foreignExpenseDraft = EntryDraft.empty(date, cardId, null).copy(
    amount = AmountExpression.ofMinor(2_500, 2),
    currency = USD,
    toAmount = AmountExpression.ofMinor(972_500, 2, padFraction = true),
    conversionSource = ConversionSource.BANK_NONCASH,
)
private val nonCashPrefill = Prefill(Money(972_500, AMD), ConversionSource.BANK_NONCASH, Bank.ARDSHINBANK, BankRateType.NONCASH, date, false)
private val postRule = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000099")),
    OperationDetails.Expense(cardId, 1_200_000, foodId, null),
    null,
    RecurrenceRule(LocalDate(2026, 10, 28), null, PeriodUnit.MONTH, 1),
    null,
    meta,
)
private val planDate = LocalDate(2026, 11, 28)
private val laterDay = LocalDate(2026, 12, 10)
private val oneTimeRule = postRule.copy(rule = RecurrenceRule(laterDay, null, PeriodUnit.DAY, 1, count = 1))
private val ruleDraft = EntryDraft.empty(date, cardId, foodId).copy(amount = AmountExpression.ofMinor(1_200_000, 2))
private val higherDraft = ruleDraft.copy(amount = AmountExpression.ofMinor(1_345_000, 2))
private val lowerDraft = ruleDraft.copy(amount = AmountExpression.ofMinor(1_000_000, 2))
private val cardBalanceData = data.copy(balances = mapOf(cardId to Money(41_285_000, AMD)))
private val usdCardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000014"))
private val usdCard = Account(usdCardId, "Card USD", AccountType.CARD, USD, true, false, Money(0, USD), date, null, null, meta)
private val gridCafe = Category(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031")), null, "Cafe", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val gridTaxi = Category(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032")), null, "Taxi", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private fun gridOperation(n: Long, details: OperationDetails) = Operation(OperationId(Uuid.fromLongs(7, n)), date, details, null, emptySet(), null, null, null, meta)
private val gridOperations = listOf(
    gridOperation(1, OperationDetails.Expense(cardId, 100_000, foodId, null)),
    gridOperation(2, OperationDetails.Expense(cardId, 110_000, foodId, null)),
    gridOperation(3, OperationDetails.Expense(cardId, 150_000, gridTaxi.id, null)),
    gridOperation(4, OperationDetails.Expense(cardId, 900_000, gridCafe.id, null)),
)
private val gridData = EntryData(listOf(card, deposit), gridOperations, listOf(food, gridCafe, gridTaxi), emptyList(), emptyList(), emptyMap())
private val gridDraft = EntryDraft.empty(date, cardId, foodId)
private val gridAmountTaxi = AmountExpression.ofMinor(150_000, 2)
private val usualGridNames = listOf("Food", "Cafe", "Taxi")
private val incomeDraft = EntryDraft.empty(date, cardId, null).copy(kind = EntryKind.Income)

class EntryUiMapperTest {

    @Test
    fun `WHEN category tile is a subcategory without icon EXPECT parent icon and color`() {
        // Prepare
        val expected = CategoryPickerItem(bareSub.id.value.toString(), "Sub", "restaurant", categoryColorOf(null, foodId))

        // Do
        val actual = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null).copy(categoryId = bareSub.id), data.copy(categories = listOf(foodWithIcon, bareSub)), false, null, date, true)
            .categoryItems.single { it.key == bareSub.id.value.toString() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category tile is a subcategory with own icon EXPECT own icon and parent color`() {
        // Prepare
        val expected = CategoryPickerItem(ownIconSub.id.value.toString(), "Sub", "local_cafe", categoryColorOf(null, foodId))

        // Do
        val actual = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null).copy(categoryId = ownIconSub.id), data.copy(categories = listOf(foodWithIcon, ownIconSub)), false, null, date, true)
            .categoryItems.single { it.key == ownIconSub.id.value.toString() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN grid amount matches past expenses EXPECT their category first in the grid`() {
        // Prepare
        val expected = listOf("Taxi", "Food", "Cafe")

        // Do
        val actual = EntryUiMapper.ready(gridDraft, gridData, false, null, date, true, gridAmount = gridAmountTaxi).categoryItems.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN grid amount is empty EXPECT usual order`() {
        // Prepare
        val expected = usualGridNames

        // Do
        val actual = EntryUiMapper.ready(gridDraft, gridData, false, null, date, true, gridAmount = AmountExpression()).categoryItems.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft amount changed but grid amount not yet EXPECT grid by grid amount`() {
        // Prepare
        val draft = gridDraft.copy(amount = gridAmountTaxi)
        val expected = usualGridNames

        // Do
        val actual = EntryUiMapper.ready(draft, gridData, false, null, date, true, gridAmount = AmountExpression()).categoryItems.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer with optional category EXPECT from-free-money tile first and usual order regardless of amount`() {
        // Prepare
        val draft = gridDraft.copy(kind = EntryKind.Transfer, toAccountId = depositId, categoryId = null, amount = gridAmountTaxi)
        val expected = listOf("Из свободных") + usualGridNames

        // Do
        val actual = EntryUiMapper.ready(draft, gridData, false, null, date, true, gridAmount = gridAmountTaxi).categoryItems.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer repays a loan EXPECT no-category tile`() {
        // Prepare
        val draft = gridDraft.copy(kind = EntryKind.Transfer, toAccountId = depositId, categoryId = null)
        val loanData = gridData.copy(accounts = listOf(card, deposit.copy(type = AccountType.LOAN)))
        val expected = "Без категории"

        // Do
        val actual = EntryUiMapper.ready(draft, loanData, false, null, date, true, gridAmount = AmountExpression()).categoryItems.first().name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category order pinned and grid amount matches other categories EXPECT pinned order`() {
        // Prepare
        val draft = gridDraft.copy(categoryId = gridCafe.id, categoryOrder = listOf(gridCafe.id, food.id, gridTaxi.id))
        val expected = listOf("Cafe", "Food", "Taxi")

        // Do
        val actual = EntryUiMapper.ready(draft, gridData, false, null, date, true, gridAmount = gridAmountTaxi).categoryItems.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no category selected EXPECT no selected key`() {
        // Do
        val actual = EntryUiMapper.ready(gridDraft.copy(categoryId = null), gridData, false, null, date, true, gridAmount = AmountExpression()).selectedCategoryKey

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN pinned order set on transfer with optional category EXPECT usual transfer grid`() {
        // Prepare
        val draft = gridDraft.copy(kind = EntryKind.Transfer, toAccountId = depositId, categoryId = null, categoryOrder = listOf(gridTaxi.id, gridCafe.id, food.id))
        val expected = listOf("Из свободных") + usualGridNames

        // Do
        val actual = EntryUiMapper.ready(draft, gridData, false, null, date, true, gridAmount = gridAmountTaxi).categoryItems.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign currency typed EXPECT matched against originals in it`() {
        // Prepare
        val original = AmountExpression.ofMinor(1_500, 2)
        val draft = gridDraft.copy(amount = original, currency = USD)
        val operations = gridOperations + listOf(
            gridOperation(5, OperationDetails.Expense(cardId, 580_000, gridTaxi.id, null, Money(1_500, USD), ConversionSource.MANUAL)),
            gridOperation(6, OperationDetails.Expense(cardId, 1_500, gridCafe.id, null)),
        )
        val expected = listOf("Taxi", "Cafe", "Food")

        // Do
        val actual = EntryUiMapper.ready(draft, gridData.copy(operations = operations), false, null, date, true, gridAmount = original).categoryItems.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income has an expense category selected EXPECT refund note under the grid`() {
        // Prepare
        val draft = incomeDraft.copy(categoryId = foodId)
        val expected = "Возврат — в конверт «Food»"

        // Do
        val actual = EntryUiMapper.ready(draft, data, false, null, date, true).refundNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income has an income category selected EXPECT no refund note`() {
        // Prepare
        val draft = incomeDraft.copy(categoryId = salaryId)
        // Do
        val actual = EntryUiMapper.ready(draft, data, false, null, date, true).refundNote

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN there are budget and off-budget accounts EXPECT only budget ones and the more chip`() {
        // Prepare
        val expected = Pair(listOf("Card"), true)

        // Do
        val ready = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null), mixedData, false, null, date, true)
        val actual = Pair(ready.fromAccounts.map { it.name }, ready.showMoreAccounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an off-budget account is selected EXPECT it in the row and no more chip`() {
        // Prepare
        val expected = Pair(listOf("Card", "Deposit"), false)

        // Do
        val ready = EntryUiMapper.ready(EntryDraft.empty(date, depositId, null), mixedData, false, null, date, true)
        val actual = Pair(ready.fromAccounts.map { it.name }, ready.showMoreAccounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row is expanded EXPECT all accounts and no more chip`() {
        // Prepare
        val expected = Pair(listOf("Card", "Deposit"), false)

        // Do
        val ready = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null), mixedData, false, null, date, true, accountsExpanded = true)
        val actual = Pair(ready.fromAccounts.map { it.name }, ready.showMoreAccounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row is expanded EXPECT off-budget accounts after the budget ones`() {
        // Prepare
        val expected = listOf("Card", "Cash", "Aaa")
        val withCash = data.copy(accounts = listOf(deposit.copy(name = "Aaa"), card, cash))

        // Do
        val ready = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null), withCash, false, null, date, true, accountsExpanded = true)
        val actual = ready.fromAccounts.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account amount is not known yet EXPECT an empty field`() {
        // Prepare
        val draft = foreignExpenseDraft.copy(toAmount = AmountExpression(), conversionSource = null)

        // Do
        val actual = EntryUiMapper.ready(draft, data, false, null, date, true).foreign?.account?.value

        // Check
        assertEquals("", actual)
    }

    @Test
    fun `WHEN no account is in the budget EXPECT all accounts and no more chip`() {
        // Prepare
        val expected = Pair(listOf("Card", "Deposit"), false)
        val noBudget = data.copy(accounts = listOf(offBudgetCard, deposit))

        // Do
        val ready = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null), noBudget, false, null, date, true)
        val actual = Pair(ready.fromAccounts.map { it.name }, ready.showMoreAccounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is a transfer EXPECT all accounts in both rows and no more chip`() {
        // Prepare
        val expected = Triple(listOf("Card", "Deposit"), listOf("Card", "Deposit"), false)
        val draft = EntryDraft.empty(date, cardId, null).copy(kind = EntryKind.Transfer, toAccountId = depositId)

        // Do
        val ready = EntryUiMapper.ready(draft, mixedData, false, null, date, true)
        val actual = Triple(ready.fromAccounts.map { it.name }, ready.toAccounts.map { it.name }, ready.showMoreAccounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is an income EXPECT no payee field`() {
        // Do
        val actual = EntryUiMapper.ready(incomeDraft, data, false, null, date, true).showPayee

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN the operation is an expense EXPECT the payee field`() {
        // Do
        val actual = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null), data, false, null, date, true).showPayee

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN card expense is in dollars EXPECT receipt and account fields with expense captions`() {
        // Prepare
        val expected = listOf(
            AmountFieldUi("Сумма в чеке", "на чеке, в валюте покупки", "25", "$ USD", AmountFieldKind.Expense),
            AmountFieldUi(
                "Спишется со счёта",
                "баланс ${formatAmount(Money(40_312_500, AMD), AmountSign.Auto)}",
                "9\u2006\u2060725",
                "֏ AMD",
                AmountFieldKind.Neutral,
            ),
        )

        // Do
        val foreign = requireNotNull(EntryUiMapper.ready(foreignExpenseDraft, cardBalanceData, false, null, date, true).foreign)
        val actual = listOf(foreign.original, foreign.account)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card income is in dollars EXPECT income captions`() {
        // Prepare
        val draft = foreignExpenseDraft.copy(kind = EntryKind.Income)
        val expected = listOf("Сумма дохода", null, "Придёт на счёт", "баланс ${formatAmount(Money(42_257_500, AMD), AmountSign.Auto)}")

        // Do
        val foreign = requireNotNull(EntryUiMapper.ready(draft, cardBalanceData, false, null, date, true).foreign)
        val actual = listOf(foreign.original.label, foreign.original.labelEnd, foreign.account.label, foreign.account.labelEnd)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is cash EXPECT no currency chip and no foreign fields`() {
        // Prepare
        val draft = EntryDraft.empty(date, cashId, null)
        val expected = Pair(null, null)

        // Do
        val ready = EntryUiMapper.ready(draft, cashData, false, null, date, true)
        val actual = Pair(ready.currencyChip, ready.foreign)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card without foreign currency EXPECT chip with the account currency`() {
        // Prepare
        val expected = CurrencyChipUi("֏ AMD")

        // Do
        val actual = EntryUiMapper.ready(EntryDraft.empty(date, cardId, null), data, false, null, date, true).currencyChip

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account amount is manual and rate is known EXPECT manual line with reset text`() {
        // Prepare
        val draft = foreignExpenseDraft.copy(accountAmountManual = true, conversionSource = ConversionSource.MANUAL)
        val prefill = PrefillState.Ready(requireNotNull(PrefillKey.of(draft, card)), nonCashPrefill)
        val expected = SourceLine("edit", "Правлено вручную", resetText = "вернуть 9\u2006\u2060725\u00A0֏")

        // Do
        val actual = EntryUiMapper.ready(draft, data, false, null, date, true, prefill).foreign?.source

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved operation was imported and is untouched EXPECT statement line`() {
        // Prepare
        val draft = foreignExpenseDraft.copy(conversionSource = ConversionSource.IMPORT, pristine = true)
        val expected = SourceLine("download", "1\u00A0\$ = 389,00\u00A0֏ · суммы из выписки, без пересчёта")

        // Do
        val actual = EntryUiMapper.ready(draft, data, true, null, date, false).foreign?.source

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting amount above rule EXPECT more than rule hint`() {
        // Prepare
        val expected = "Больше, чем по правилу, на 1\u2006\u2060450\u00A0֏"

        // Do
        val actual = EntryUiMapper.ready(higherDraft, data, false, null, date, true, post = PostContext(postRule, planDate, false)).from.hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting amount below rule EXPECT less than rule hint`() {
        // Prepare
        val expected = "Меньше, чем по правилу, на 2\u2006\u2060000\u00A0֏"

        // Do
        val actual = EntryUiMapper.ready(lowerDraft, data, false, null, date, true, post = PostContext(postRule, planDate, false)).from.hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting amount of rule EXPECT no hint and no switch`() {
        // Prepare
        val expected = null to false

        // Do
        val ready = EntryUiMapper.ready(ruleDraft, data, false, null, date, true, post = PostContext(postRule, planDate, false))
        val actual = ready.from.hint to requireNotNull(ready.post).switchVisible

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting amount other than rule EXPECT switch visible with rule amount in caption`() {
        // Prepare
        val expected = true to "выкл. — правило остаётся с 12\u2006\u2060000\u00A0֏"

        // Do
        val post = EntryUiMapper.ready(higherDraft, data, false, null, date, true, post = PostContext(postRule, planDate, false)).post
        val actual = requireNotNull(post).switchVisible to post.switchSubtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one-time rule is edited to another amount EXPECT no switch for the following ones`() {
        // Prepare
        val expected = false

        // Do
        val post = EntryUiMapper.ready(higherDraft.copy(date = laterDay), data, false, null, date, true, post = PostContext(oneTimeRule, laterDay, false)).post
        val actual = requireNotNull(post).switchVisible

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN future date is set on post of a repeating rule and of a one-time one EXPECT future note only for the one-time`() {
        // Prepare
        val expected = listOf(null, SaveWay.FUTURE_NOTE)

        // Do
        val actual = listOf(postRule, oneTimeRule).map { rule ->
            EntryUiMapper.ready(ruleDraft.copy(date = laterDay), data, false, null, date, true, post = PostContext(rule, laterDay, false)).futureNote
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation posted from a rule is moved after today EXPECT tags field kept and no future note`() {
        // Prepare
        val stored = gridOperation(9, OperationDetails.Expense(cardId, 1_200_000, foodId, null)).copy(recurringOperationId = postRule.id)
        val expected = true to null

        // Do
        val ready = EntryUiMapper.ready(ruleDraft.copy(date = laterDay), data, true, null, date, true, stored = stored)
        val actual = ready.showTags to ready.futureNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one-time rule is posted EXPECT planned badge without category and category name with it`() {
        // Prepare
        val expected = listOf("Запланированная", "Регулярная", "Food")
        val noCategory = OperationDetails.Expense(cardId, 1_200_000, null, null)

        // Do
        val actual = listOf(
            oneTimeRule.copy(details = noCategory),
            postRule.copy(details = noCategory),
            oneTimeRule,
        ).map { rule ->
            val draft = ruleDraft.copy(categoryId = (rule.details as OperationDetails.Expense).categoryId)
            requireNotNull(EntryUiMapper.ready(draft, data, false, null, date, true, post = PostContext(rule, planDate, false)).post).badge
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting with switch on EXPECT caption with new amount`() {
        // Prepare
        val expected = "вкл. — следующие будут на 13\u2006\u2060450\u00A0֏"

        // Do
        val actual = EntryUiMapper.ready(higherDraft, data, false, null, date, true, post = PostContext(postRule, planDate, true)).post?.switchSubtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting EXPECT title amount meta and plan text of rule`() {
        // Prepare
        val expected = Triple("Провести", "по правилу 12\u2006\u2060000\u00A0֏", "по плану 28 ноября, не проведена")

        // Do
        val ready = EntryUiMapper.ready(ruleDraft, data, false, null, date, true, post = PostContext(postRule, planDate, false))
        val actual = Triple(ready.title, ready.from.labelEnd, requireNotNull(ready.post).planText)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense typed EXPECT amount field shows balance after it`() {
        // Prepare
        val draft = EntryDraft.empty(date, cardId, null).copy(amount = AmountExpression.ofMinor(1_840_000, 2))
        val expected = AmountFieldUi(
            "Сумма расхода",
            "баланс ${formatAmount(Money(39_445_000, AMD), AmountSign.Auto)}",
            "18\u2006\u2060400",
            "֏ AMD",
            AmountFieldKind.Expense,
        )

        // Do
        val actual = EntryUiMapper.ready(draft, cardBalanceData, false, null, date, true).from

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense exceeds balance EXPECT negative balance label`() {
        // Prepare
        val balanceData = data.copy(balances = mapOf(cardId to Money(1_000_000, AMD)))
        val draft = EntryDraft.empty(date, cardId, null).copy(amount = AmountExpression.ofMinor(1_840_000, 2))
        val expected = "баланс ${formatAmount(Money(-840_000, AMD), AmountSign.Auto)}" to true

        // Do
        val from = EntryUiMapper.ready(draft, balanceData, false, null, date, true).from
        val actual = from.labelEnd to from.labelEndNegative

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN editing operation EXPECT balance changed by the difference`() {
        // Prepare
        val stored = Operation(
            OperationId(Uuid.parse("00000000-0000-0000-0000-000000000031")), date,
            OperationDetails.Expense(cardId, 630_000, null, null),
            null, emptySet(), null, null, null, meta,
        )
        val draft = EntryDraft.empty(date, cardId, null).copy(amount = AmountExpression.ofMinor(1_840_000, 2))
        val expected = "баланс ${formatAmount(Money(40_075_000, AMD), AmountSign.Auto)}"

        // Do
        val actual = EntryUiMapper.ready(draft, cardBalanceData, true, null, date, true, stored = stored).from.labelEnd

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer in one currency typed EXPECT balances of both accounts after it`() {
        // Prepare
        val balanceData = cashData.copy(balances = mapOf(cardId to Money(41_285_000, AMD), cashId to Money(-5_000_000, AMD)))
        val draft = EntryDraft.empty(date, cardId, null).copy(
            kind = EntryKind.Transfer,
            toAccountId = cashId,
            amount = AmountExpression.ofMinor(1_840_000, 2),
        )
        val expected = BalanceUi("баланс ${formatAmount(Money(39_445_000, AMD), AmountSign.Auto)}", false) to
            BalanceUi("баланс ${formatAmount(Money(-3_160_000, AMD), AmountSign.Auto)}", true)

        // Do
        val ready = EntryUiMapper.ready(draft, balanceData, false, null, date, true)
        val actual = ready.fromBalance to ready.toBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies typed EXPECT credited account field shows its balance after it`() {
        // Prepare
        val balanceData = data.copy(
            accounts = listOf(card, usdCard),
            balances = mapOf(cardId to Money(41_285_000, AMD), usdCardId to Money(124_015, USD)),
        )
        val draft = EntryDraft.empty(date, cardId, null).copy(
            kind = EntryKind.Transfer,
            toAccountId = usdCardId,
            amount = AmountExpression.ofMinor(1_840_000, 2),
            toAmount = AmountExpression.ofMinor(4_700, 2),
        )
        val expected = "баланс ${formatAmount(Money(128_715, USD), AmountSign.Auto)}"

        // Do
        val actual = EntryUiMapper.ready(draft, balanceData, false, null, date, true).to?.labelEnd

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting a rule from an account below zero EXPECT rule amount label not negative`() {
        // Prepare
        val balanceData = data.copy(balances = mapOf(cardId to Money(-500_000, AMD)))
        val expected = "по правилу 12\u2006\u2060000\u00A0֏" to false

        // Do
        val from = EntryUiMapper.ready(ruleDraft, balanceData, false, null, date, true, post = PostContext(postRule, planDate, false)).from
        val actual = from.labelEnd to from.labelEndNegative

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting a transfer rule EXPECT no balances at account rows`() {
        // Prepare
        val balanceData = cashData.copy(balances = mapOf(cardId to Money(41_285_000, AMD), cashId to Money(5_000_000, AMD)))
        val rule = postRule.copy(details = OperationDetails.Transfer(cardId, 1_200_000, cashId, 1_200_000, null))
        val draft = ruleDraft.copy(kind = EntryKind.Transfer, toAccountId = cashId, categoryId = null)
        val expected = null to null

        // Do
        val ready = EntryUiMapper.ready(draft, balanceData, false, null, date, true, post = PostContext(rule, planDate, false))
        val actual = ready.fromBalance to ready.toBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from off-budget account in other currency to budget EXPECT free money row on the receiving field`() {
        // Prepare
        val usdDeposit = deposit.copy(currency = USD)
        val draft = EntryDraft.empty(date, depositId, null).copy(kind = EntryKind.Transfer, toAccountId = cardId)
        val expected = EnvelopeSpec(BudgetTarget.Free, "свободно", YearMonth(2026, 11), EnvelopeSlot.To)

        // Do
        val actual = EntryUiMapper.ready(draft, data.copy(accounts = listOf(card, usdDeposit)), false, null, date, true).envelopeSpec

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN purchase in other currency EXPECT the row on the account amount field`() {
        // Prepare
        val expected = EnvelopeSpec(BudgetTarget.Free, "свободно", YearMonth(2026, 11), EnvelopeSlot.Account)

        // Do
        val actual = EntryUiMapper.ready(foreignExpenseDraft, data, false, null, date, true).envelopeSpec

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is posted EXPECT no envelope row`() {
        // Do
        val actual = EntryUiMapper.ready(ruleDraft, data, false, null, date, true, post = PostContext(postRule, planDate, false)).envelopeSpec

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN envelope row filled for the account amount field EXPECT it on that field only`() {
        // Prepare
        val line = EnvelopeLineUi("свободно", "1 000 ֏", negative = false)
        val ready = EntryUiMapper.ready(foreignExpenseDraft, data, false, null, date, true)
        val expected = Pair(line, null)

        // Do
        val filled = ready.withEnvelope(line)
        val actual = Pair(filled.foreign?.account?.envelope, filled.foreign?.original?.envelope)

        // Check
        assertEquals(expected, actual)
    }
}
