package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.account.LoanTerms
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedAccount
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

internal const val DEBT_ACCOUNT_TYPE = "debt"

internal class AccountMappingResult(
    val accounts: List<MappedAccount>,
    val debtAccountIds: Set<String>,
    val currencyByAccount: Map<String, CurrencyCode>,
)

internal fun periodUnitOf(value: String?): PeriodUnit? = when (value?.lowercase()) {
    "day" -> PeriodUnit.DAY
    "week" -> PeriodUnit.WEEK
    "month" -> PeriodUnit.MONTH
    "year" -> PeriodUnit.YEAR
    else -> null
}

private fun accountTypeOf(type: String): AccountType? = when (type) {
    "cash" -> AccountType.CASH
    "ccard" -> AccountType.CARD
    "checking", "emoney" -> AccountType.BANK_ACCOUNT
    "deposit" -> AccountType.DEPOSIT
    "loan" -> AccountType.LOAN
    else -> null
}

private fun parseDateOrNull(text: String?): LocalDate? =
    text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private fun loanTermsOf(account: ZenAccount): LoanTerms? {
    val percent = account.percent?.let {
        try {
            FixedDecimal.parse(normalizeZenDecimal(it.literal))
        } catch (e: NumberFormatException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    } ?: return null
    val startDate = parseDateOrNull(account.startDate) ?: return null
    val periodUnit = periodUnitOf(account.endDateOffsetInterval)
    val periodCount = account.endDateOffset?.takeIf { periodUnit != null }
    val payoffUnit = periodUnitOf(account.payoffInterval)
    val payoffStep = account.payoffStep?.takeIf { it != 0 && payoffUnit != null }
    return LoanTerms(
        interestRatePercent = percent,
        startDate = startDate,
        periodCount = periodCount,
        periodUnit = periodUnit.takeIf { periodCount != null },
        capitalization = account.capitalization ?: false,
        payoffStep = payoffStep,
        payoffUnit = payoffUnit.takeIf { payoffStep != null },
    )
}

internal fun mapAccounts(
    diff: ZenmoneyDiff,
    currencies: Map<Int, CurrencyCode>,
    earliestOperationByAccount: Map<String, LocalDate>,
    today: LocalDate,
    notes: MappingNotes,
): AccountMappingResult {
    val debtIds = diff.account.filter { it.type == DEBT_ACCOUNT_TYPE }.map { it.id }.toSet()
    val accounts = mutableListOf<MappedAccount>()
    val currencyByAccount = mutableMapOf<String, CurrencyCode>()
    for (account in diff.account) {
        if (account.id in debtIds) continue
        val type = accountTypeOf(account.type)
        if (type == null || account.title.isBlank()) {
            notes.skip(EntityKind.ACCOUNT, SkipReason.UNSUPPORTED_SHAPE)
            continue
        }
        val currency = account.instrument?.let { currencies[it] }
        if (currency == null) {
            notes.skip(EntityKind.ACCOUNT, SkipReason.UNKNOWN_INSTRUMENT)
            continue
        }
        val start = account.startBalance.toMinorOrNull(currency)
        val balance = account.balance.toMinorOrNull(currency)
        if (start == null || balance == null) {
            notes.skip(EntityKind.ACCOUNT, SkipReason.INVALID_AMOUNT)
            continue
        }
        if (start.rounded) notes.roundedAmounts++
        if (balance.rounded) notes.roundedAmounts++
        val hasTerms = type == AccountType.DEPOSIT || type == AccountType.LOAN
        val terms = if (hasTerms) loanTermsOf(account) else null
        if (hasTerms && terms == null) notes.incompleteLoanTerms++
        val firstOperation = earliestOperationByAccount[account.id]
        val startDate = listOfNotNull(firstOperation, terms?.startDate).minOrNull() ?: today
        accounts += MappedAccount(
            zenId = account.id,
            input = AccountInput(
                name = account.title,
                type = type,
                currency = currency,
                inBudget = account.inBalance,
                archived = account.archive,
                startBalanceMinor = start.minor,
                startDate = startDate,
                loanTerms = terms,
            ),
            expectedBalance = Money(balance.minor, currency),
            zenChanged = Instant.fromEpochSeconds(account.changed),
        )
        currencyByAccount[account.id] = currency
    }
    return AccountMappingResult(accounts, debtIds, currencyByAccount)
}
