package app.moneytracker.imports.zenmoney.importer

import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.imports.zenmoney.ZenmoneyImporter
import app.moneytracker.imports.zenmoney.ZenmoneyMapper
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.ImportProgress
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.ImportStage
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.rates.HistoricalRatesLoader
import app.moneytracker.imports.zenmoney.rates.RatesLoadResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

internal class DefaultZenmoneyImporter(
    private val mapper: ZenmoneyMapper,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val tags: TagRepository,
    private val payees: PayeeRepository,
    private val recurring: RecurringOperationRepository,
    private val operations: OperationRepository,
    private val budget: BudgetRepository,
    private val settings: SettingsRepository,
    private val ratesLoader: HistoricalRatesLoader,
    private val clock: Clock,
    private val timeZone: TimeZone = TimeZone.currentSystemDefault(),
) : ZenmoneyImporter {

    override suspend fun import(
        diff: ZenmoneyDiff,
        selectedReminderIds: Set<String>,
        onProgress: (ImportProgress) -> Unit,
    ): ImportReport {
        val today = clock.now().toLocalDateTime(timeZone).date
        val mapped = withContext(Dispatchers.Default) { mapper.map(diff, selectedReminderIds, today) }
        val report = ReportBuilder()
        val warnings = mapped.warnings.toMutableList()
        mapped.skips.forEach { report.skipped(it.entity, it.reason) }
        val resolver = ReferenceResolver(accounts, categories, tags, payees, recurring, report)

        fun stage(stage: ImportStage, count: Int) = onProgress(ImportProgress(stage, count, count))

        val applied = SettingsWriter(settings).apply(mapped.mainCurrency, today)
        warnings += applied.warnings
        stage(ImportStage.SETTINGS, 1)

        resolver.writeAccounts(mapped.accounts)
        stage(ImportStage.ACCOUNTS, mapped.accounts.size)
        resolver.writeCategories(mapped.categories)
        stage(ImportStage.CATEGORIES, mapped.categories.size)
        resolver.writeLabels(mapped.labels)
        stage(ImportStage.LABELS, mapped.labels.size)
        resolver.writePayees(mapped.payees)
        stage(ImportStage.PAYEES, mapped.payees.size)
        resolver.writeRecurring(mapped.recurring)
        stage(ImportStage.RECURRING, mapped.recurring.size)

        val operationWriter = OperationWriter(operations, resolver, report)
        operationWriter.write(mapped.operations, mapped.deletedOperations) { done, total ->
            onProgress(ImportProgress(ImportStage.OPERATIONS, done, total))
        }
        if (operationWriter.recurringLinkNotUpdated > 0) {
            warnings += ImportWarning(ImportWarningKind.RECURRING_LINK_ONLY_ON_CREATE, operationWriter.recurringLinkNotUpdated)
        }

        val referenceAllocations = AllocationWriter(budget, resolver, report).write(
            mapped.allocations,
            mapped.staleAllocations,
            applied.startMonth,
            applied.mainCurrency,
        )
        stage(ImportStage.ALLOCATIONS, mapped.allocations.count { it.zeroSkipReason == null })

        val ratesResult = loadRates(mapped.accounts.map { it.input.currency }, applied, mapped.firstOperationDate, today)
        stage(ImportStage.RATES, 1)

        val mismatches = BalanceCheck(accounts, resolver).check(mapped.accounts)
        stage(ImportStage.BALANCE_CHECK, mapped.accounts.size)

        settings.setLastImportAt(clock.now())
        return ImportReport(
            entities = report.build(),
            referenceAllocations = referenceAllocations,
            balanceMismatches = mismatches,
            ratesResult = ratesResult,
            warnings = warnings,
        )
    }

    override suspend fun importedReminderIds(): Set<String> =
        recurring.observeRecurringOperations().first()
            .filter { it.meta.deletedAt == null }
            .mapNotNull { it.externalRef?.takeIf { ref -> ref.source == ExternalSource.ZENMONEY }?.id }
            .toSet()

    private suspend fun loadRates(
        accountCurrencies: List<CurrencyCode>,
        applied: AppliedSettings,
        firstOperationDate: LocalDate?,
        today: LocalDate,
    ): RatesLoadResult? {
        val quote = applied.mainCurrency ?: return null
        val from = firstOperationDate ?: return null
        val foreign = accountCurrencies.filter { it != quote }.toSet()
        if (foreign.isEmpty()) return null
        return try {
            ratesLoader.loadHistory(foreign, quote, from, today)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            RatesLoadResult.Unavailable
        }
    }
}
