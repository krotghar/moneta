package app.moneytracker.feature.imports.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.moneytracker.core.database.DesktopDatabasePlatform
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.Route
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.feature.imports.ImportViewModel
import app.moneytracker.feature.imports.di.importModule
import app.moneytracker.feature.imports.ui.ImportRouteScreen
import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.di.zenmoneyModule
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import app.moneytracker.imports.zenmoney.token.DesktopZenmoneyTokenStore
import kotlinx.coroutines.runBlocking
import org.koin.compose.KoinApplication
import org.koin.compose.viewmodel.koinViewModel
import org.koin.dsl.koinConfiguration
import org.koin.dsl.module
import java.nio.file.Files
import java.nio.file.Path

/**
 * The real import flow in a window, for a manual run on a real account.
 *
 * Everything lives in a temporary directory that is removed on exit; `~/.money-tracker` is not touched.
 * If `ZM_TOKEN_FILE` is set, the token is copied from that file into the temporary token store programmatically:
 * it is never typed, shown or printed, and the screen opens with a saved token.
 * Only counters are printed to stdout, as `LIVE ...` lines when the flow reaches the summary.
 */
internal fun runLive() {
    val tempDir = Files.createTempDirectory("mt-import-live")
    Runtime.getRuntime().addShutdownHook(Thread { tempDir.toFile().deleteRecursively() })

    val tokenStore = DesktopZenmoneyTokenStore(tempDir.resolve("zenmoney.token"))
    System.getenv("ZM_TOKEN_FILE")?.takeIf { it.isNotBlank() }?.let { source ->
        try {
            val text = Files.readString(Path.of(source)).trim()
            if (text.isNotEmpty()) runBlocking { tokenStore.save(ZenmoneyToken(text)) }
            println("LIVE tokenFile=${if (text.isEmpty()) "empty" else "copied"}")
        } catch (error: Exception) {
            println("LIVE tokenFile=failed(${error::class.simpleName})")
        }
    }

    val modules = listOf(
        databaseModule(DesktopDatabasePlatform(tempDir.resolve("live.db").toFile())),
        ratesModule,
        zenmoneyModule,
        importModule,
        // Last, so that it replaces the store that zenmoneyModule points at `~/.money-tracker`.
        module { single<ZenmoneyTokenStore> { tokenStore } },
    )

    application {
        val windowState = rememberWindowState(size = DpSize(420.dp, 900.dp))
        Window(onCloseRequest = ::exitApplication, title = "Импорт из Дзен-мани — временная база", state = windowState) {
            val storeOwner = remember {
                object : ViewModelStoreOwner {
                    override val viewModelStore = ViewModelStore()
                }
            }
            DisposableEffect(storeOwner) { onDispose { storeOwner.viewModelStore.clear() } }
            val navigator = remember {
                object : Navigator {
                    override fun navigateTo(route: Route) = Unit
                    override fun navigateBack() = exitApplication()
                }
            }
            CompositionLocalProvider(LocalViewModelStoreOwner provides storeOwner) {
                KoinApplication(configuration = koinConfiguration { modules(modules) }) {
                    ImportRouteScreen(navigator)
                    SummaryCounters()
                }
            }
        }
    }
}

@Composable
private fun SummaryCounters() {
    val viewModel = koinViewModel<ImportViewModel>()
    LaunchedEffect(viewModel) {
        viewModel.state.collect { state ->
            if (state is ImportUiState.Summary) printCounters(state.report, viewModel.tokenSaveFailed.value)
        }
    }
}

/** Counters only: no names, amounts, dates or paths. */
private fun printCounters(report: ImportReport, tokenSaveFailed: Boolean) {
    report.entities.forEach { (entity, counters) ->
        val skipped = counters.skipped.entries.joinToString("") { (reason, count) -> " skipped[${reason.name}]=$count" }
        println(
            "LIVE ${entity.name} created=${counters.created} updated=${counters.updated} " +
                "unchanged=${counters.unchanged} deletedHere=${counters.deletedHere}$skipped",
        )
    }
    println("LIVE referenceAllocations=${report.referenceAllocations}")
    report.warnings.forEach { println("LIVE warnings[${it.kind.name}]=${it.count}") }
    println("LIVE balanceMismatches=${report.balanceMismatches.size}")
    println("LIVE rates=${report.ratesResult?.let { it::class.simpleName } ?: "none"}")
    println("LIVE tokenSaveFailed=$tokenSaveFailed")
}
