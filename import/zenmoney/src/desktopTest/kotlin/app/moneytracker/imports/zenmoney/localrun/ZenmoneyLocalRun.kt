package app.moneytracker.imports.zenmoney.localrun

import app.moneytracker.core.database.DesktopDatabasePlatform
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.imports.zenmoney.api.ZenmoneyApiClient
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiffParser
import app.moneytracker.imports.zenmoney.importer.DefaultZenmoneyImporter
import app.moneytracker.imports.zenmoney.mapper.DefaultZenmoneyMapper
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import app.moneytracker.imports.zenmoney.rates.UnavailableHistoricalRates
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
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
            for (run in 1..2) {
                if (run == 2) offset = 1.days
                lateinit var report: ImportReport
                val time = measureTime { report = importer.import(diff, allRules) {} }
                print(run, report, time.inWholeMilliseconds)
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
