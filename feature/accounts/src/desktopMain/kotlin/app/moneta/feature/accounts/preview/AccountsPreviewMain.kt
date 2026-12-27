package app.moneta.feature.accounts.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.accounts.editor.AccountEditorViewModel
import org.koin.core.module.dsl.viewModel
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.accounts.card.AccountCardScreen
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.card.CardPlan
import app.moneta.feature.accounts.card.CardPlanMapper
import app.moneta.feature.accounts.card.DepositBlock
import app.moneta.feature.accounts.di.accountsModule
import app.moneta.feature.accounts.editor.AccountFormContent
import app.moneta.feature.accounts.editor.AccountFormScreen
import app.moneta.feature.accounts.list.AccountsDetail
import app.moneta.feature.accounts.list.AccountsScreen
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.schedule.LoanScheduleContent
import app.moneta.feature.accounts.schedule.LoanScheduleMapper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import org.koin.compose.KoinIsolatedContext
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Clock
import kotlin.time.Instant

/** A screen of the preview: shown in the `run` window by [name] and written by `snapshot`; [prepare] changes the data. */
internal class PreviewScreen(
    val name: String,
    val width: Int = 390,
    val height: Int = 844,
    /** The window counts as wide: `LocalWindowLayout` is its size, and the picture is the area beside the side panel. */
    val wide: Boolean = false,
    /** Leaves the open form halfway through, so the picture has its question about the typed text. */
    val leaves: Boolean = false,
    val prepare: suspend (Koin, PreviewIds) -> Unit = { _, _ -> },
    val content: @Composable (Koin, PreviewIds) -> Unit,
)

private val PreviewScreen.areaWidth: Int
    get() = if (wide) width - (WindowLayout(width.dp, height.dp).size?.sidebarWidth?.value?.toInt() ?: 0) else width

private suspend fun PreviewScreen.seed(koin: Koin): PreviewIds {
    val ids = seedPreviewData(koin, PREVIEW_TODAY)
    if (wide) seedWidePreviewData(koin, ids, PREVIEW_TODAY)
    prepare(koin, ids)
    return ids
}

@Composable
private fun PreviewScreen.Show(koin: Koin, ids: PreviewIds, guard: MtLeaveGuard? = null) {
    if (wide) {
        CompositionLocalProvider(
            LocalWindowLayout provides WindowLayout(width.dp, height.dp),
            LocalLeaveGuard provides guard,
        ) { content(koin, ids) }
    } else {
        content(koin, ids)
    }
}

/** Navigation of the preview goes nowhere: the screens are looked at one by one. */
internal object PreviewNavigator : Navigator {
    override fun navigateTo(route: Route) = println("Preview: navigate to $route")
    override fun navigateBack() = println("Preview: navigate back")
}

@Composable
private fun WithAccount(koin: Koin, id: AccountId, content: @Composable (Account) -> Unit) {
    val account by produceState<Account?>(null, id) { value = koin.get<AccountRepository>().observeAccount(id).first() }
    account?.let { content(it) }
}

private fun allPreviews(): List<PreviewScreen> = listOf(
    PreviewScreen("accounts") { _, _ -> AccountsScreen(PreviewNavigator) },
    PreviewScreen("deposit-goal") { _, ids -> AccountCardScreen(PreviewNavigator, ids.deposit.value.toString()) },
    PreviewScreen(
        "deposit-nogoal",
        prepare = { koin, ids -> koin.get<AccountRepository>().updatePlanning(ids.deposit, null, null) },
    ) { _, ids -> AccountCardScreen(PreviewNavigator, ids.deposit.value.toString()) },
    PreviewScreen(
        "deposit-nodate",
        prepare = { koin, ids -> koin.get<AccountRepository>().updatePlanning(ids.deposit, AccountGoal(amd(3_000_000), null), null) },
    ) { _, ids -> AccountCardScreen(PreviewNavigator, ids.deposit.value.toString()) },
    PreviewScreen("deposit-expanded", height = 700) { koin, ids ->
        WithAccount(koin, ids.deposit) { account ->
            val plan = CardPlanMapper.map(account, 200_000_000L, PREVIEW_TODAY, depositExpanded = true, rule = null)
            Column(Modifier.padding(Spacing.space4)) { (plan as? CardPlan.Deposit)?.let { DepositBlock(it) {} } }
        }
    },
    PreviewScreen("loan-norule") { _, ids -> AccountCardScreen(PreviewNavigator, ids.loan.value.toString()) },
    PreviewScreen("loan-rule", prepare = { koin, ids -> seedLoanRule(koin, ids) }) { _, ids ->
        AccountCardScreen(PreviewNavigator, ids.loan.value.toString())
    },
    PreviewScreen(
        "loan-below",
        prepare = { koin, ids ->
            koin.get<AccountRepository>().updatePlanning(ids.loan, null, LoanPlan(amd(3_000_000), LoanPaymentKind.ANNUITY, amd(10_000)))
        },
    ) { _, ids -> AccountCardScreen(PreviewNavigator, ids.loan.value.toString()) },
    PreviewScreen("schedule", width = 844, height = 390) { koin, ids ->
        WithAccount(koin, ids.loan) { LoanScheduleContent(LoanScheduleMapper.map(it, PREVIEW_TODAY)) {} }
    },
    PreviewScreen("form-deposit") { koin, ids ->
        WithAccount(koin, ids.deposit) {
            AccountFormContent("Изменить счёт", AccountForm.of(it), {}, {}, onArchiveToggle = {}, onDelete = {}, today = PREVIEW_TODAY)
        }
    },
    PreviewScreen("form-loan", height = 1200) { koin, ids ->
        WithAccount(koin, ids.loan) {
            AccountFormContent("Изменить счёт", AccountForm.of(it), {}, {}, onArchiveToggle = {}, onDelete = {}, today = PREVIEW_TODAY)
        }
    },
    PreviewScreen("form-new") { _, _ -> AccountFormScreen(PreviewNavigator) },
    PreviewScreen("wide-accounts", WIDE_WIDTH, WIDE_HEIGHT, wide = true) { _, _ -> AccountsScreen(PreviewNavigator, initialDetail = null) },
    PreviewScreen("wide-deposit", WIDE_WIDTH, WIDE_HEIGHT, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.deposit.value.toString()))
    },
    PreviewScreen("wide-1920-deposit", 1920, 1080, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.deposit.value.toString()))
    },
    PreviewScreen("wide-loan", WIDE_WIDTH, WIDE_HEIGHT, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.loan.value.toString()))
    },
    PreviewScreen("wide-new", WIDE_WIDTH, WIDE_HEIGHT, wide = true) { _, _ ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.New())
    },
    PreviewScreen("wide-schedule", WIDE_WIDTH, WIDE_HEIGHT, wide = true) { koin, ids ->
        WithAccount(koin, ids.loan) { LoanScheduleContent(LoanScheduleMapper.map(it, PREVIEW_TODAY)) {} }
    },
    PreviewScreen("wide-narrowest-deposit", 900, 700, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.deposit.value.toString()))
    },
) + listOf(1024, 1280, 1440, 1920).flatMap { width -> shellPreviews(width, if (width == 1920) 1080 else 800) } +
    // Tall enough to show the end of the wide form.
    PreviewScreen("shell-1280-edit-whole", 1280, 1500, wide = true, prepare = ::typeDeposit) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Edit(ids.deposit.value.toString()))
    } +
    PreviewScreen("shell-1280-deposit-whole", 1280, 1300, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.deposit.value.toString()))
    } +
    PreviewScreen("shell-1280-loan-whole", 1280, 1100, wide = true, prepare = { koin, ids -> seedLoanRule(koin, ids) }) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.loan.value.toString()))
    } +
    formPreviews()

/** The card layout at one width of the window: the list alone, a card, and both forms asking about the typed text. */
private fun shellPreviews(width: Int, height: Int): List<PreviewScreen> = listOf(
    PreviewScreen("shell-$width-accounts", width, height, wide = true) { _, _ -> AccountsScreen(PreviewNavigator, initialDetail = null) },
    PreviewScreen("shell-$width-deposit", width, height, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.deposit.value.toString()))
    },
    PreviewScreen("shell-$width-new-question", width, height, wide = true, leaves = true, prepare = { koin, _ -> typeNewAccount(koin) }) { _, _ ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.New())
    },
    PreviewScreen("shell-$width-edit-question", width, height, wide = true, leaves = true, prepare = ::typeDeposit) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Edit(ids.deposit.value.toString()))
    },
    PreviewScreen("shell-$width-loan", width, height, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.loan.value.toString()))
    },
    PreviewScreen("shell-$width-card", width, height, wide = true) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = AccountsDetail.Card(ids.card.value.toString()))
    },
    PreviewScreen("shell-$width-schedule", width, height, wide = true) { koin, ids ->
        WithAccount(koin, ids.loan) { LoanScheduleContent(LoanScheduleMapper.map(it, PREVIEW_TODAY)) {} }
    },
)

/** The new-account form opens with a name already typed. */
private fun typeNewAccount(koin: Koin) {
    val blank = AccountForm.blank(CurrencyCode("AMD"), PREVIEW_TODAY)
    koin.loadModules(
        listOf(
            module {
                viewModel { AccountEditorViewModel(get(), get(), get(), get()).also { it.draft.edit(blank.copy(name = "Копилка на отпуск"), blank) } }
            },
        ),
    )
}

/** The edit form of the deposit opens with a changed name. */
private suspend fun typeDeposit(koin: Koin, ids: PreviewIds) {
    val opened = AccountForm.of(checkNotNull(koin.get<AccountRepository>().observeAccount(ids.deposit).first()))
    koin.loadModules(
        listOf(
            module {
                viewModel { (accountId: AccountId) ->
                    AccountCardViewModel(accountId, get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()).also {
                        it.draft.edit(opened.copy(name = "Вклад на ремонт"), opened)
                    }
                }
            },
        ),
    )
}

/**
 * The «Счета» screens, the cards of a deposit and a loan, the full schedule and the form on synthetic data in an
 * in-memory database (the real `~/.moneta` is never touched): `./gradlew :feature:accounts:run [--args="<screen>"]` —
 * a window with a theme switch; `--args="snapshot <dir> [light|dark] [screen…]"` writes PNGs of every screen (or the
 * named ones) in both themes or in the named one. The dark theme goes in a separate JVM run.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "snapshot") {
        val rest = args.drop(2)
        val themes = rest.filter { it == "light" || it == "dark" }.toSet()
        return snapshot(File(args.getOrElse(1) { "build/accounts-preview" }), themes, rest.filterNot { it == "light" || it == "dark" }.toSet())
    }
    val screen = allPreviews().firstOrNull { it.name == args.firstOrNull() } ?: allPreviews().first()
    val app = previewKoin(PREVIEW_TODAY)
    val ids = runBlocking { screen.seed(app.koin) }
    application {
        val state = rememberWindowState(size = DpSize((screen.width + 10).dp, (screen.height + 16).coerceAtMost(900).dp))
        Window(onCloseRequest = ::exitApplication, title = "moneta. — счета (синтетика)", state = state) {
            var dark by remember { mutableStateOf(false) }
            PreviewFrame(app, dark) {
                Box(Modifier.fillMaxSize()) {
                    screen.Show(app.koin, ids)
                    Switch(checked = dark, onCheckedChange = { dark = it }, modifier = Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

@Composable
private fun PreviewFrame(app: KoinApplication, dark: Boolean, content: @Composable () -> Unit) {
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    KoinIsolatedContext(context = app) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            MonetaTheme(darkTheme = dark) {
                Surface(color = MonetaTheme.colors.surface) { content() }
            }
        }
    }
}

private fun previewKoin(today: LocalDate): KoinApplication {
    val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.IO
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    // «Today» is fixed so the preview does not depend on the real date; the clock steps by a millisecond on every
    // reading, so rows created one after another have different creation times.
    val steppingClock = object : Clock {
        private val millis = AtomicLong(PREVIEW_CLOCK_START_MILLIS)
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis.getAndIncrement())
    }
    val fixed = module {
        single<TodaySource> { TodaySource { flowOf(today) } }
        single<Clock> { steppingClock }
        single { UndoHistory() }
        single {
            BudgetService(
                settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                computeDispatcher = Dispatchers.Default,
            )
        }
    }
    return koinApplication { modules(databaseModule(platform), ratesModule, accountsModule, fixed) }
}

private fun snapshot(dir: File, themes: Set<String>, only: Set<String>) {
    dir.mkdirs()
    val scale = 2f
    val screens = allPreviews().filter { only.isEmpty() || it.name in only }
    listOf(false to "light", true to "dark").filter { themes.isEmpty() || it.second in themes }.forEach { (dark, themeName) ->
        screens.forEach { screen ->
            // A fresh database per screen: a screen may change data.
            val app = previewKoin(PREVIEW_TODAY)
            val ids = runBlocking { screen.seed(app.koin) }
            val guard = MtLeaveGuard()
            ImageComposeScene(width = (screen.areaWidth * scale).toInt(), height = (screen.height * scale).toInt(), density = Density(scale)) {
                PreviewFrame(app, dark) { screen.Show(app.koin, ids, guard) }
            }.use { scene ->
                var time = 0L
                repeat(SETTLE_FRAMES) { frame ->
                    if (screen.leaves && frame == SETTLE_FRAMES / 2) guard.leave {}
                    scene.render(time)
                    time += FRAME_NANOS
                    Thread.sleep(FRAME_SLEEP_MILLIS)
                }
                val bytes = scene.render(time).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                File(dir, "${screen.name}-$themeName.png").writeBytes(bytes)
            }
            app.close()
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}

private const val WIDE_WIDTH = 1280
private const val WIDE_HEIGHT = 800
private const val PREVIEW_CLOCK_START_MILLIS = 1_795_000_000_000L
private const val SETTLE_FRAMES = 40
private const val FRAME_NANOS = 50_000_000L
private const val FRAME_SLEEP_MILLIS = 25L
