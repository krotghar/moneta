package app.moneta.imports.zenmoney.localrun

import app.moneta.core.database.DesktopDatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.imports.zenmoney.api.ZenmoneyApiClient
import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.dto.ZenmoneyDiffParser
import app.moneta.imports.zenmoney.importer.DefaultZenmoneyImporter
import app.moneta.imports.zenmoney.mapper.DefaultZenmoneyMapper
import app.moneta.imports.zenmoney.model.ImportReport
import app.moneta.imports.zenmoney.model.MappedDetails
import app.moneta.imports.zenmoney.model.MappedImport
import app.moneta.imports.zenmoney.model.PayeeRef
import app.moneta.imports.zenmoney.model.ZenmoneyToken
import app.moneta.imports.zenmoney.rates.UnavailableHistoricalRates
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import kotlin.test.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.time.measureTime

/**
 * Manual run on real data, excluded from the normal `desktopTest` (see build.gradle.kts).
 *
 * `ZM_DUMP=<path to a diff dump> ./gradlew :import:zenmoney:desktopTest -PzmLocalRun --rerun-tasks`
 * or `ZM_TOKEN_FILE=<path to a file with the token>` to fetch the diff from the live API instead.
 *
 * The second run uses a clock one day ahead and must create nothing; all recurring candidates are selected.
 * Prints only counters (no names, amounts or dates); exceptions only by class name.
 */
class ZenmoneyLocalRun {

    @Test
    fun `local run on real data`() {
        val dumpPath = System.getenv("ZM_DUMP")
        val tokenPath = System.getenv("ZM_TOKEN_FILE")
        check(dumpPath != null || tokenPath != null) { "Set ZM_DUMP (a diff dump) or ZM_TOKEN_FILE (a token file)" }

        val databaseFile = File.createTempFile("zm-local-run", ".db")
        try {
            runImportTwice(dumpPath, tokenPath, databaseFile)
        } catch (error: Throwable) {
            println("LOCALRUN failed: ${error::class.simpleName}")
            throw IllegalStateException("Local run failed: ${error::class.simpleName}")
        } finally {
            databaseFile.parentFile.listFiles { file -> file.name.startsWith(databaseFile.name) }
                ?.forEach { it.delete() }
        }
    }

    private fun runImportTwice(dumpPath: String?, tokenPath: String?, databaseFile: File) = runBlocking {
        val diff = loadDiff(dumpPath, tokenPath)
        var offset = Duration.ZERO
        val clock = object : Clock {
            override fun now(): Instant = Clock.System.now() + offset
        }
        val application = koinApplication {
            modules(databaseModule(DesktopDatabasePlatform(databaseFile)), module { single<Clock> { clock } })
        }
        try {
            val koin = application.koin
            val mapper = DefaultZenmoneyMapper()
            val importer = DefaultZenmoneyImporter(
                mapper = mapper,
                accounts = koin.get<AccountRepository>(),
                categories = koin.get<CategoryRepository>(),
                tags = koin.get<TagRepository>(),
                payees = koin.get<PayeeRepository>(),
                recurring = koin.get<RecurringOperationRepository>(),
                operations = koin.get<OperationRepository>(),
                budget = koin.get<BudgetRepository>(),
                settings = koin.get<SettingsRepository>(),
                ratesLoader = UnavailableHistoricalRates,
                clock = clock,
            )
            val allRules = mapper.recurringCandidates(diff).map { it.zenId }.toSet()
            printDebtCounterparties(mapper.map(diff, allRules, clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date))
            for (run in 1..2) {
                if (run == 2) offset = 1.days
                lateinit var report: ImportReport
                val time = measureTime { report = importer.import(diff, allRules) {} }
                print(run, report, time.inWholeMilliseconds)
                printRecurring(run, koin.get<RecurringOperationRepository>(), clock.now())
                printDebts(run, koin, clock.now())
                if (run == 2) {
                    val createdOnRepeat = report.entities.values.sumOf { it.created }
                    println("LOCALRUN repeat createdTotal=$createdOnRepeat")
                    check(createdOnRepeat == 0) { "Repeated import created records" }
                }
            }
        } finally {
            application.close()
        }
    }

    private suspend fun printRecurring(run: Int, repository: RecurringOperationRepository, now: Instant) {
        val today = now.toLocalDateTime(TimeZone.currentSystemDefault()).date
        val rules = repository.observeRecurringOperations().first()
        val expected = RecurringPlan.expected(rules, repository.observeHandled().first(), today)
        println(
            "LOCALRUN run=$run recurring rules=${rules.size} trackFrom=${rules.count { it.trackFrom != null }} " +
                "expectedOverdue=${expected.count { it.date < today }}",
        )
    }

    private suspend fun printDebts(run: Int, koin: Koin, now: Instant) {
        val today = now.toLocalDateTime(TimeZone.currentSystemDefault()).date
        val operations = koin.get<OperationRepository>().observeOperations(OperationFilter(kind = OperationKind.DEBT)).first()
        val currencies = koin.get<AccountRepository>().observeAccounts().first().associate { it.id to it.currency }
        val payees = koin.get<PayeeRepository>().observePayees().first()
        val people = DebtLedger.people(operations, currencies, payees, today)
        println(
            "LOCALRUN run=$run debts operations=${operations.size} people=${people.size} " +
                "open=${people.count { !it.settled }} settled=${people.count { it.settled }}",
        )
    }

    /**
     * Why there may be fewer people than counterparties: a name matching the title of a debt merchant or another
     * name (ignoring case and surrounding spaces) becomes the same person.
     */
    private fun printDebtCounterparties(mapped: MappedImport) {
        val refs = mapped.operations.mapNotNull { (it.details as? MappedDetails.Debt)?.counterparty }.toSet()
        val merchants = refs.filterIsInstance<PayeeRef.Merchant>()
        val names = refs.filterIsInstance<PayeeRef.Name>().map { it.text }
        val fold = { text: String -> text.trim().lowercase() }
        val merchantTitles = mapped.payees.filter { it.ref in merchants }.map { fold(it.name) }.toSet()
        val folded = names.map(fold).toSet()
        println(
            "LOCALRUN debtCounterparties merchants=${merchants.size} names=${names.size} " +
                "namesFolded=${folded.size} namesMatchingMerchant=${folded.count { it in merchantTitles }}",
        )
    }

    private suspend fun loadDiff(dumpPath: String?, tokenPath: String?): ZenmoneyDiff {
        if (dumpPath != null) return ZenmoneyDiffParser.parse(File(dumpPath).readText())
        val token = ZenmoneyToken(File(tokenPath!!).readText().trim())
        val httpClient = HttpClient(OkHttp)
        try {
            return ZenmoneyApiClient(httpClient, Clock.System).fetchFullDiff(token)
        } finally {
            httpClient.close()
        }
    }

    private fun print(run: Int, report: ImportReport, millis: Long) {
        println("LOCALRUN run=$run timeMs=$millis")
        report.entities.forEach { (kind, counters) ->
            println(
                "LOCALRUN run=$run $kind created=${counters.created} updated=${counters.updated} " +
                    "unchanged=${counters.unchanged} deletedHere=${counters.deletedHere} skipped=${counters.skipped}",
            )
        }
        println("LOCALRUN run=$run referenceAllocations=${report.referenceAllocations}")
        println("LOCALRUN run=$run accountsWithBalanceMismatch=${report.balanceMismatches.size}")
        println("LOCALRUN run=$run rates=${report.ratesResult}")
        println("LOCALRUN run=$run warnings=${report.warnings}")
    }
}
