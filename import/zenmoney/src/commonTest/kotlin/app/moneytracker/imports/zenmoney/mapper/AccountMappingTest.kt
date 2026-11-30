package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.account.LoanTerms
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.MappedAccount
import app.moneytracker.imports.zenmoney.model.MappedSkip
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val RUB = CurrencyCode("RUB")
private val today = LocalDate(2026, 1, 15)
private val mapper = DefaultZenmoneyMapper()

private val baseDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(id = 1, shortTitle = "RUB")),
    user = listOf(ZenUser(id = 10, parent = null, currency = 1)),
)

private val cashAccount = ZenAccount(
    id = "acc-cash",
    title = "Wallet",
    type = "cash",
    instrument = 1,
    inBalance = true,
    startBalance = ZenAmount("100"),
    balance = ZenAmount("150.5"),
    changed = 1000,
)

private val expectedCash = MappedAccount(
    zenId = "acc-cash",
    input = AccountInput(
        name = "Wallet",
        type = AccountType.CASH,
        currency = RUB,
        inBudget = true,
        archived = false,
        startBalanceMinor = 10000,
        startDate = today,
        loanTerms = null,
    ),
    expectedBalance = Money(15050, RUB),
    zenChanged = Instant.fromEpochSeconds(1000),
)

private val depositAccount = cashAccount.copy(
    id = "acc-deposit",
    title = "Deposit",
    type = "deposit",
    percent = ZenAmount("7.5"),
    startDate = "2024-02-01",
    endDateOffset = 12,
    endDateOffsetInterval = "month",
    capitalization = true,
    payoffStep = 1,
    payoffInterval = "month",
)

private val expectedDepositTerms = LoanTerms(
    interestRatePercent = FixedDecimal.parse("7.5"),
    startDate = LocalDate(2024, 2, 1),
    periodCount = 12,
    periodUnit = PeriodUnit.MONTH,
    capitalization = true,
    payoffStep = 1,
    payoffUnit = PeriodUnit.MONTH,
)

private val earlyTransaction = ZenTransaction(
    id = "tx-early",
    date = "2023-05-01",
    income = ZenAmount("10"),
    incomeAccount = "acc-cash",
    incomeInstrument = 1,
)

class AccountMappingTest {

    @Test
    fun `WHEN account is in balance EXPECT it is in budget with expected balance`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount))
        val expected = listOf(expectedCash)

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is not in balance EXPECT it is not in budget`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount.copy(inBalance = false)))
        val expected = listOf(expectedCash.copy(input = expectedCash.input.copy(inBudget = false)))

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is a debt account EXPECT it is not an account but is remembered as debt`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount.copy(id = "acc-debt", type = "debt", inBalance = true)))
        val expected = Pair(emptyList<MappedAccount>(), setOf("acc-debt"))

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.accounts, result.debtAccountIds)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts have different Zenmoney types EXPECT matching account types`() {
        // Prepare
        val diff = baseDiff.copy(
            account = listOf(
                cashAccount.copy(id = "1", type = "cash"),
                cashAccount.copy(id = "2", type = "ccard"),
                cashAccount.copy(id = "3", type = "checking"),
                cashAccount.copy(id = "4", type = "emoney"),
                cashAccount.copy(id = "5", type = "deposit"),
                cashAccount.copy(id = "6", type = "loan"),
            ),
        )
        val expected = listOf(
            AccountType.CASH,
            AccountType.CARD,
            AccountType.BANK_ACCOUNT,
            AccountType.BANK_ACCOUNT,
            AccountType.DEPOSIT,
            AccountType.LOAN,
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts.map { it.input.type }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account type is unknown EXPECT skipped as unsupported`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount.copy(type = "mystery")))
        val expected = listOf(MappedSkip(EntityKind.ACCOUNT, SkipReason.UNSUPPORTED_SHAPE))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is archived EXPECT archived flag`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount.copy(archive = true)))
        val expected = listOf(expectedCash.copy(input = expectedCash.input.copy(archived = true)))

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start balance is negative EXPECT negative start balance in minor units`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount.copy(startBalance = ZenAmount("-20.25"))))
        val expected = listOf(expectedCash.copy(input = expectedCash.input.copy(startBalanceMinor = -2025)))

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has live operations EXPECT start date of the earliest one ignoring deleted`() {
        // Prepare
        val deleted = earlyTransaction.copy(id = "tx-deleted", date = "2020-01-01", deleted = true)
        val later = earlyTransaction.copy(id = "tx-later", date = "2024-01-01")
        val diff = baseDiff.copy(
            account = listOf(cashAccount),
            transaction = listOf(later, earlyTransaction, deleted),
        )
        val expected = LocalDate(2023, 5, 1)

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts.single().input.startDate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no operations EXPECT today as start date`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount))
        val expected = today

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts.single().input.startDate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit starts before its first operation EXPECT earlier of the two as start date`() {
        // Prepare
        val diff = baseDiff.copy(
            account = listOf(depositAccount),
            transaction = listOf(earlyTransaction.copy(date = "2025-01-01", incomeAccount = "acc-deposit")),
        )
        val expected = LocalDate(2024, 2, 1)

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts.single().input.startDate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has full parameters EXPECT loan terms`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(depositAccount))
        val expected = expectedDepositTerms

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts.single().input.loanTerms

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payoff step is zero EXPECT payoff step and unit are null`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(depositAccount.copy(payoffStep = 0)))
        val expected = expectedDepositTerms.copy(payoffStep = null, payoffUnit = null)

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts.single().input.loanTerms

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payoff step has no known unit EXPECT payoff step and unit are null`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(depositAccount.copy(payoffInterval = null)))
        val expected = expectedDepositTerms.copy(payoffStep = null, payoffUnit = null)

        // Do
        val actual = mapper.map(diff, emptySet(), today).accounts.single().input.loanTerms

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has no percent EXPECT no loan terms and a warning`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(depositAccount.copy(percent = null)))
        val expected = Pair(null, listOf(ImportWarning(ImportWarningKind.LOAN_TERMS_INCOMPLETE, 1)))

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.accounts.single().input.loanTerms, result.warnings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account instrument is unknown EXPECT skipped with unknown instrument`() {
        // Prepare
        val diff = baseDiff.copy(account = listOf(cashAccount.copy(instrument = 99)))
        val expected = listOf(MappedSkip(EntityKind.ACCOUNT, SkipReason.UNKNOWN_INSTRUMENT))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN user has a parent and an owner EXPECT main currency of the owner`() {
        // Prepare
        val diff = baseDiff.copy(
            instrument = listOf(ZenInstrument(1, "RUB"), ZenInstrument(2, "USD")),
            user = listOf(ZenUser(id = 11, parent = 10, currency = 2), ZenUser(id = 10, parent = null, currency = 1)),
        )
        val expected = RUB

        // Do
        val actual = mapper.map(diff, emptySet(), today).mainCurrency

        // Check
        assertEquals(expected, actual)
    }
}
