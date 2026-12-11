package app.moneta.feature.accounts.preview

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.core.Koin

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

/** The «today» of the canvas of deposits and loans; screens are snapshotted on it. */
internal val PREVIEW_TODAY = LocalDate(2026, 12, 1)

internal class PreviewIds(
    val cash: AccountId,
    val card: AccountId,
    val usdCard: AccountId,
    val deposit: AccountId,
    val loan: AccountId,
)

internal fun amd(drams: Long): Long = drams * 100

internal val DEPOSIT_GOAL = AccountGoal(amd(3_000_000), LocalDate(2027, 6, 15))
internal val LOAN_PLAN = LoanPlan(amd(3_000_000), LoanPaymentKind.ANNUITY, amd(64_300))

/** Synthetic data of the canvas: three budget accounts, a deposit with a goal and a car loan. No real data. */
internal suspend fun seedPreviewData(koin: Koin, today: LocalDate): PreviewIds {
    val settings = koin.get<SettingsRepository>()
    val accounts = koin.get<AccountRepository>()
    val categories = koin.get<CategoryRepository>()
    val operations = koin.get<OperationRepository>()
    val rates = koin.get<ExchangeRateRepository>()

    settings.setMainCurrency(AMD)
    settings.setBudgetStartMonth(YearMonth(today.year, 1))
    rates.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("387.5"), RateSource.CBA))
    // The budget counts the dollar card from its start at the rate of that day: the list then shows a small revaluation gap.
    rates.upsert(ExchangeRateInput(LocalDate(today.year, 1, 1), USD, AMD, FixedDecimal.parse("389"), RateSource.CBA))

    val yearStart = LocalDate(today.year, 1, 1)
    val cash = accounts.create(AccountInput("Наличные", AccountType.CASH, AMD, true, false, amd(62_300), yearStart, null))
    val card = accounts.create(AccountInput("Карта Ameria", AccountType.CARD, AMD, true, false, amd(412_850), yearStart, null))
    val usdCard = accounts.create(AccountInput("Карта USD", AccountType.CARD, USD, true, false, 124_015, yearStart, null))
    val depositStart = LocalDate(2025, 6, 15)
    val deposit = accounts.create(
        AccountInput(
            name = "Накопительный",
            type = AccountType.DEPOSIT,
            currency = AMD,
            inBudget = false,
            archived = false,
            startBalanceMinor = amd(1_985_110),
            startDate = depositStart,
            loanTerms = LoanTerms(FixedDecimal.parse("9"), depositStart, 24, PeriodUnit.MONTH, true, 1, PeriodUnit.MONTH),
        ),
    )
    accounts.updatePlanning(deposit, DEPOSIT_GOAL, null)
    val loanStart = LocalDate(2024, 10, 20)
    val loan = accounts.create(
        AccountInput(
            name = "Автокредит",
            type = AccountType.LOAN,
            currency = AMD,
            inBudget = false,
            archived = false,
            startBalanceMinor = -amd(1_850_000),
            startDate = LocalDate(2026, 11, 21),
            loanTerms = LoanTerms(FixedDecimal.parse("14"), loanStart, 60, PeriodUnit.MONTH, false, null, null),
        ),
    )
    accounts.updatePlanning(loan, null, LOAN_PLAN)

    val interest = categories.create(CategoryInput(null, "Проценты", CategoryKind.INCOME, false, 0, "percent"))
    operations.create(
        OperationInput(LocalDate(2026, 11, 15), OperationDetails.Income(deposit, amd(14_890), interest, null), "Проценты за октябрь", emptySet()),
    )
    return PreviewIds(cash, card, usdCard, deposit, loan)
}

/** A monthly transfer on the 20th from the Ameria card to the loan: the rule the «Создать» button would make. */
internal suspend fun seedLoanRule(koin: Koin, ids: PreviewIds) {
    koin.get<RecurringOperationRepository>().create(
        RecurringOperationInput(
            details = OperationDetails.Transfer(ids.card, amd(64_300), ids.loan, amd(64_300), null),
            comment = "Автокредит",
            rule = RecurrenceRule(LocalDate(2026, 12, 20), null, PeriodUnit.MONTH, 1, monthDay = 20),
        ),
    )
}
