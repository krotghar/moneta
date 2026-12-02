package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.imports.zenmoney.ZenmoneyMapper
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.MappedImport
import app.moneytracker.imports.zenmoney.model.RecurringCandidate
import kotlinx.datetime.LocalDate

class DefaultZenmoneyMapper : ZenmoneyMapper {

    override fun recurringCandidates(diff: ZenmoneyDiff): List<RecurringCandidate> =
        recurringCandidatesOf(diff.withoutBlankNames(MappingNotes()))

    private fun recurringCandidatesOf(diff: ZenmoneyDiff): List<RecurringCandidate> {
        val notes = MappingNotes()
        val currencies = instrumentCurrencies(diff)
        val dates = liveOperationDates(diff)
        val accounts = mapAccounts(diff, currencies, dates.earliestByAccount, LocalDate.fromEpochDays(0), notes)
        return mapRecurringCandidates(diff, contextOf(diff, currencies, accounts, notes))
    }

    override fun map(diff: ZenmoneyDiff, selectedReminderIds: Set<String>, today: LocalDate): MappedImport {
        val notes = MappingNotes()
        return mapNamed(diff.withoutBlankNames(notes), selectedReminderIds, today, notes)
    }

    private fun mapNamed(
        diff: ZenmoneyDiff,
        selectedReminderIds: Set<String>,
        today: LocalDate,
        notes: MappingNotes,
    ): MappedImport {
        val currencies = instrumentCurrencies(diff)
        val main = mainCurrency(diff, currencies)
        val dates = liveOperationDates(diff)
        val accounts = mapAccounts(diff, currencies, dates.earliestByAccount, today, notes)
        val context = contextOf(diff, currencies, accounts, notes)

        val recurring = mapRecurring(diff, selectedReminderIds, context)
        val operations = mapOperations(diff, context, recurring.recurring.map { it.zenId }.toSet())
        val categories = mapCategories(diff)
        val spending = BudgetSpending(
            operations = operations.operations,
            budgetAccountIds = context.budgetAccountIds,
            accountCurrency = context.accountCurrency,
            expenseCategoryZenIds = categories.filter { it.kind == CategoryKind.EXPENSE }.map { it.zenId }.toSet(),
        )
        val budgets = mapBudgets(diff, main, dates.firstDate, categories.map { it.zenId }.toSet(), spending, notes)

        val warnings = buildList {
            if (notes.roundedAmounts > 0) add(ImportWarning(ImportWarningKind.AMOUNTS_ROUNDED, notes.roundedAmounts))
            if (notes.incompleteLoanTerms > 0) {
                add(ImportWarning(ImportWarningKind.LOAN_TERMS_INCOMPLETE, notes.incompleteLoanTerms))
            }
            if (notes.ignoredReminderPoints > 0) {
                add(ImportWarning(ImportWarningKind.REMINDER_POINTS_IGNORED, notes.ignoredReminderPoints))
            }
            if (notes.transferTagsAsLabels > 0) {
                add(ImportWarning(ImportWarningKind.TRANSFER_TAGS_AS_LABELS, notes.transferTagsAsLabels))
            }
            if (diff.budget.isNotEmpty()) add(ImportWarning(ImportWarningKind.BUDGET_INCLUDES_PLANNED))
        }
        return MappedImport(
            mainCurrency = main,
            accounts = accounts.accounts,
            debtAccountIds = accounts.debtAccountIds,
            categories = categories,
            labels = mapLabels(diff, operations.usedLabelZenIds),
            payees = mapPayees(diff),
            operations = operations.operations,
            deletedOperations = operations.deleted,
            allocations = budgets.allocations,
            staleAllocations = budgets.stale,
            recurring = recurring.recurring,
            firstOperationDate = dates.firstDate,
            skips = notes.skips,
            warnings = warnings,
        )
    }

    private fun contextOf(
        diff: ZenmoneyDiff,
        currencies: Map<Int, CurrencyCode>,
        accounts: AccountMappingResult,
        notes: MappingNotes,
    ) = MappingContext(
        currencies = currencies,
        accountCurrency = accounts.currencyByAccount,
        accountTitles = accounts.accounts.associate { it.zenId to it.input.name },
        budgetAccountIds = accounts.accounts.filter { it.input.inBudget }.map { it.zenId }.toSet(),
        debtAccountIds = accounts.debtAccountIds,
        tagTitles = diff.tag.associate { it.id to it.title },
        merchantTitles = diff.merchant.associate { it.id to it.title },
        notes = notes,
    )
}
