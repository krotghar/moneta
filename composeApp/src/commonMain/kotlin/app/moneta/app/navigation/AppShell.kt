package app.moneta.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.app.OpenWork
import app.moneta.app.more.MoreRequests
import app.moneta.app.more.MoreTab
import app.moneta.app.palette.ShellActions
import app.moneta.app.palette.ShellOverlayState
import app.moneta.app.palette.ShellOverlays
import app.moneta.app.palette.overlayKey
import app.moneta.app.palette.showRoot
import app.moneta.core.budget.BudgetHealth
import app.moneta.core.budget.BudgetService
import app.moneta.core.designsystem.component.MtFab
import app.moneta.core.designsystem.component.MtNavigationBar
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtSidebar
import app.moneta.core.designsystem.component.MtUndoToast
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.NavBadge
import app.moneta.core.designsystem.component.NavItem
import app.moneta.core.designsystem.component.mtLayerOpening
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.navigation.AccountsRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsRoute
import app.moneta.core.navigation.BudgetRoute
import app.moneta.core.navigation.DebtPersonRoute
import app.moneta.core.navigation.DebtsRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.OperationsRoute
import app.moneta.core.navigation.Route
import app.moneta.core.navigation.RecurringRoute
import app.moneta.core.navigation.SettingsRoute
import app.moneta.core.navigation.SyncRoute
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.JoinLink
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.WebLoginLinkInbox
import app.moneta.feature.backup.settings.ReportForm
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.feed.LocalShellSnackbar
import app.moneta.feature.operations.feed.NewOperation
import app.moneta.feature.operations.feed.SyncButtonViewModel
import app.moneta.feature.reminders.AwaitingReminder
import app.moneta.feature.reminders.ReminderNotificationEffect
import app.moneta.feature.reminders.ReminderPermissionEffect
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.feature.backup.ui.WebSignInLinkDialog
import app.moneta.feature.update.UpdateController
import app.moneta.feature.update.ui.UpdateSheetHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth
import org.koin.compose.getKoin
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private class Tab(val item: NavItem, val route: Route)

/** The count of occurrences that wait for «Провести» (7.6): one-time and repeating rules alike. */
private fun NavItem.withAwaiting(count: Int): NavItem =
    if (count > 0) copy(plannedCount = count, badgeDescription = "ждут проведения: $count") else this

private fun NavItem.withHealth(health: BudgetHealth): NavItem = when (health) {
    BudgetHealth.NotStarted -> this
    is BudgetHealth.Tracked -> when (health.status) {
        BudgetHealth.Status.Ok -> copy(badge = NavBadge.Positive, badgeDescription = "всё в порядке")
        BudgetHealth.Status.Overspent -> copy(badge = NavBadge.Warning, badgeDescription = "есть перерасход, покройте")
        BudgetHealth.Status.Short -> copy(badge = NavBadge.Error, badgeDescription = "денег не хватает")
    }
}

private val tabs = listOf(
    Tab(NavItem("Операции", "receipt_long"), OperationsRoute),
    Tab(NavItem("Счета", "account_balance_wallet"), AccountsRoute),
    Tab(NavItem("Бюджет", "donut_large"), BudgetRoute()),
    Tab(NavItem("Аналитика", "bar_chart"), AnalyticsRoute),
    Tab(NavItem("Ещё", "menu"), SettingsRoute),
)

private val fabRoutes = listOf(OperationsRoute::class)

private const val TAKE_BACK = "Вернуть"

/** The widest card. */
private val FORM_CARD = 380.dp

/** Screens with a FAB of their own: the shell snackbar stands above it, not over it. */
private val ownFabRoutes = listOf(DebtsRoute::class, DebtPersonRoute::class)

/** Screens with a FAB of their own that the snackbar stands beside, like beside the «+» of the shell. */
private val besideFabRoutes = listOf(RecurringRoute::class)

/**
 * Navigation of the five sections, each with its own back stack. A narrow window: the bottom bar, the «new operation»
 * FAB on the «Операции» root and the «Операция удалена» snackbar with «Вернуть». A wide one: the side panel with the
 * accounts and sync, the keyboard shortcuts and the message of the undo history. On both, a move that would lose what was
 * typed asks first.
 */
@Composable
internal fun AppShell(quickEntries: QuickEntryInbox?, screenEntries: ScreenEntryInbox? = null, openWork: OpenWork? = null) {
    val controllers = tabs.map { rememberNavController() }
    val selected = rememberSaveable { mutableIntStateOf(openWork?.startSection?.takeIf { it in tabs.indices } ?: FIRST_TAB) }
    val stacks = remember(controllers) { TabStacks(controllers, selected) }
    val guard = remember { MtLeaveGuard() }
    val navigators = remember(controllers) { controllers.map { GuardedNavigator(NavControllerNavigator(it), guard) } }
    val navigator = navigators[stacks.selected]
    val feedRequests = koinInject<FeedRequests>()
    // Remembered: the graphs are built with them. The operations of an envelope, asked for by «Бюджет».
    val openCategory = remember(guard, stacks, feedRequests) {
        { categoryId: CategoryId, month: YearMonth ->
            guard.leave {
                stacks.showFeed()
                feedRequests.openCategory(categoryId, month)
            }
        }
    }
    // Every tab gets its graph and restored stack now, not when its NavHost is first composed: after the activity is
    // recreated on another tab, «Операции» would have no stack for its first frame, and so no FAB.
    val viewModelStore = checkNotNull(LocalViewModelStoreOwner.current).viewModelStore
    // The operations of an account, asked for by «Счета».
    val openAccount = remember(guard, stacks, feedRequests) {
        { id: AccountId ->
            guard.leave {
                stacks.showFeed()
                feedRequests.selectAccount(id)
            }
        }
    }
    controllers.forEachIndexed { index, controller ->
        controller.ensureGraph(viewModelStore, tabs[index].route) { appDestinations(navigators[index], openAccount, openCategory) }
    }
    // Keyed by the tab: unkeyed, the collected state keeps the previous tab's stack for a frame after a switch (FAB blink).
    val screens = key(stacks.current) { stacks.current.currentBackStack.collectAsState().value }.screens
    val destination = screens.lastOrNull()?.destination
    val showFab = destination?.let { current -> fabRoutes.any { route -> current.hierarchy.any { it.hasRoute(route) } } } == true
    val liftSnackbar = destination?.let { current -> ownFabRoutes.any { route -> current.hierarchy.any { it.hasRoute(route) } } } == true
    val ownFabBeside = destination?.let { current -> besideFabRoutes.any { route -> current.hierarchy.any { it.hasRoute(route) } } } == true
    val tabStates = rememberSaveableStateHolder()
    val deletion = koinInject<OperationDeletion>()
    val pending by deletion.pending.collectAsState()
    val shellSnackbar = remember { SnackbarHostState() }
    val seenDepth = remember { intArrayOf(0) }
    val undo = koinInject<UndoHistory>()
    viewModel<ScreenExitGuard>(factory = viewModelFactory { initializer { ScreenExitGuard(deletion, feedRequests) } })
    val scope = rememberCoroutineScope()
    LaunchedEffect(deletion) { deletion.messages.collect { shellSnackbar.showSnackbar(it) } }
    val updates = koinInject<UpdateController>()
    val hasUpdate by updates.hasUpdate.collectAsState()
    val budgetService = koinInject<BudgetService>()
    val planner = koinInject<RecurringPlanner>()
    // `null` until the planner answers: a zero of the first frame must not take the shown reminder away.
    val awaitingKnown by remember(planner) { planner.observeAwaiting().map<_, Int?> { it.size } }.collectAsState(null)
    val awaiting = awaitingKnown ?: 0
    // A future operation was saved or something waits: the moment to ask for the notification permission (once).
    val wantsReminders by remember(planner) { planner.observeFeed().map(AwaitingReminder::wantsPermission) }.collectAsState(false)
    ReminderPermissionEffect(wantsReminders)
    awaitingKnown?.let { ReminderNotificationEffect(it) }
    val health by remember(budgetService) { budgetService.observeHealth().catch { emit(BudgetHealth.NotStarted) } }.collectAsState(BudgetHealth.NotStarted)
    // One long-lived collector: resetting `nudge` in `onNudgeShown` must not restart (and cancel) the snackbar being shown.
    LaunchedEffect(updates) {
        updates.nudge.filterNotNull().collect { info ->
            updates.onNudgeShown(info)
            val result = shellSnackbar.showSnackbar("Доступна версия ${info.versionName}", actionLabel = "Подробнее", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) updates.openSheet()
        }
    }
    // An invitation link the app was opened with leads to «Ещё» → «Синхронизация», which opens the join form.
    val koin = getKoin()
    val joinLinks = remember { koin.getOrNull<JoinLinkInbox>() }
    val pendingJoin by (joinLinks?.pending ?: remember { MutableStateFlow<JoinLink?>(null) }).collectAsState()
    val webLogins = remember { koin.getOrNull<WebLoginLinkInbox>() }
    if (webLogins != null) WebSignInLinkDialog(webLogins, koinInject())
    val settingsTab = tabs.indexOfFirst { it.route == SettingsRoute }
    val onSyncScreen = destination?.hasRoute(SyncRoute::class) == true
    val syncEngine = remember { koin.getOrNull<SyncEngine>() }
    val familyScope = koinInject<FamilyScope>()
    LaunchedEffect(syncEngine) { syncEngine?.status?.collect(familyScope::onSync) }
    // An app shortcut or the «Счёт» widget opens a new operation of its kind over the «Операции» feed, whatever was open
    // before.
    val pendingEntry by (quickEntries?.pending ?: remember { MutableStateFlow<QuickEntry?>(null) }).collectAsState()
    // A home-screen widget opens «Темп месяца» in «Аналитика» or the budget of the current month, as a shortcut does.
    val pendingScreen by (screenEntries?.pending ?: remember { MutableStateFlow<ScreenEntry?>(null) }).collectAsState()

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = stacks.backLeavesTab(screens),
        onBackCompleted = { guard.leave(stacks::onBackAtTabRoot) },
    )
    val navItems = tabs.map {
        when {
            it.route == SettingsRoute -> it.item.copy(badge = if (hasUpdate) NavBadge.Error else NavBadge.None)
            it.route is BudgetRoute -> it.item.withHealth(health)
            it.route == OperationsRoute -> it.item.withAwaiting(awaiting)
            else -> it.item
        }
    }
    val showsNavigation = screens.showsNavigationBar()
    val showsSidebar = screens.showsSidebar()
    // Every way out of an editor asks first. «Новая операция» and an account of the panel lead to the feed.
    fun openSection(index: Int) = guard.leave { stacks.onTabTap(index) }
    fun newLine() = guard.leave {
        stacks.showFeed()
        feedRequests.newOperation(NewOperation.Line)
    }
    // The feed is what the user sees: its section is open and nothing lies over it.
    val onFeed = stacks.selected == FIRST_TAB && screens.size <= 1
    fun newOperation() {
        // The feed asks itself: the form of a new operation that is open there already stays.
        if (onFeed) return feedRequests.newOperation()
        guard.leave {
            stacks.showFeed()
            feedRequests.newOperation()
        }
    }
    fun openAccount(id: AccountId) = guard.leave {
        // The second click takes the filter off; from elsewhere it only leads to the account.
        stacks.showFeed()
        if (onFeed) feedRequests.toggleAccount(id) else feedRequests.selectAccount(id)
    }
    val overlays = koinInject<ShellOverlayState>()
    val moreRequests = koinInject<MoreRequests>()
    val reportForm = koinInject<ReportForm>()
    val uriHandler = LocalUriHandler.current
    val actions = ShellActions(
        section = ::openSection,
        newOperation = ::newOperation,
        // Not the toggle of the side panel: the choice of an account always shows its operations.
        account = { id ->
            guard.leave {
                stacks.showFeed()
                feedRequests.selectAccount(id)
            }
        },
        open = { section, route ->
            guard.leave {
                stacks.showRoot(section)
                navigators[section].navigateTo(route)
            }
        },
        more = { tab ->
            guard.leave {
                stacks.showRoot(settingsTab)
                moreRequests.open(tab)
            }
        },
        report = {
            reportForm.open(
                scope,
                onAddress = {
                    // On its own: the form is not busy while the message is up.
                    if (runCatching { uriHandler.openUri(it) }.isFailure) scope.launch { shellSnackbar.showSnackbar(ReportForm.NO_BROWSER) }
                },
                onBlocked = { shellSnackbar.showSnackbar(ReportForm.BLOCKED) },
            )
        },
    )
    MtWindowLayout {
        val wide = isWideLayout()
        val sidebar = wide && showsSidebar
        if (openWork != null) {
            SideEffect {
                openWork.section = stacks.selected
                // On a narrow window whatever is open over a section may be a form without a guard.
                openWork.isFormTyped = { guard.formTyped || !wide && screens.size > 1 }
                openWork.isFieldTyped = { guard.fieldTyped }
            }
        }
        LaunchedEffect(pending, wide) {
            val id = pending ?: return@LaunchedEffect
            if (wide) {
                recordDeletion(id, deletion, undo)
                return@LaunchedEffect
            }
            shellSnackbar.currentSnackbarData?.dismiss()
            val result = shellSnackbar.showSnackbar("Операция удалена", actionLabel = TAKE_BACK, duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) deletion.undo(id) else deletion.settle(id)
        }
        // «Вернуть» would lie on «Сохранить» of the form just opened. The form left by the deletion itself is not one.
        LaunchedEffect(stacks.current, screens.size, wide) {
            val opened = screens.size > seenDepth[0]
            seenDepth[0] = screens.size
            if (opened && !wide && !showsNavigation) shellSnackbar.currentSnackbarData?.takeIf { it.visuals.actionLabel == TAKE_BACK }?.dismiss()
        }
        // On a narrow window the messages of the history are snackbars: the one that was up when the window narrowed,
        // then those of the edits made on a phone. Not `collectLatest`: the snackbar would close itself.
        LaunchedEffect(wide) {
            if (wide) return@LaunchedEffect
            var narrowed = true
            var showing: Job? = null
            undo.notice.collect { notice ->
                val carried = narrowed
                narrowed = false
                if (notice == null) return@collect
                if (!carried && (!notice.onPhone || notice.done)) {
                    // Left in the history, it would be said again once the window is made anew.
                    if (notice.done) undo.dismiss(notice)
                    return@collect
                }
                // «Вернуть» is for the last edit: a newer one takes the message of the one before.
                if (notice.onPhone && notice.canUndo) showing?.cancel()
                showing = launch {
                    val action = if (notice.canUndo) TAKE_BACK else null
                    val result = shellSnackbar.showSnackbar(notice.text, actionLabel = action, duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) undo.undo(notice) else undo.dismiss(notice)
                }
            }
        }
        LaunchedEffect(pendingJoin, stacks.selected, onSyncScreen, wide) {
            if (pendingJoin == null || onSyncScreen) return@LaunchedEffect
            // A device already in a family ignores the link: no reason to lead the user to the sync screen.
            if (syncEngine != null && runCatching { syncEngine.isActive() }.getOrDefault(false)) {
                joinLinks?.consume()
                return@LaunchedEffect
            }
            guard.leaveForRequest(drop = { joinLinks?.consume() }) {
                if (stacks.selected != settingsTab) stacks.onTabTap(settingsTab) else navigator.navigateTo(SyncRoute)
            }
        }

        LaunchedEffect(pendingEntry, stacks.selected, wide) {
            val entry = pendingEntry ?: return@LaunchedEffect
            // Switch now, open the entry when the effect restarts on «Операции»: the editor opens over the shown feed.
            val onFirstTab = stacks.selected == FIRST_TAB
            guard.leaveForRequest(drop = { quickEntries?.consume() }) {
                stacks.onTabTap(FIRST_TAB)
                if (onFirstTab) {
                    quickEntries?.consume()
                    navigators[FIRST_TAB].navigateTo(OperationEditorRoute(prefillKind = entry.kind.name, prefillAccountId = entry.accountId))
                }
            }
        }

        LaunchedEffect(pendingScreen, stacks.selected, wide) {
            val screen = pendingScreen ?: return@LaunchedEffect
            val tab = when (screen) {
                ScreenEntry.PACE -> tabs.indexOfFirst { it.route == AnalyticsRoute }
                ScreenEntry.BUDGET -> tabs.indexOfFirst { it.route is BudgetRoute }
                // A tap on the selected tab brings its stack back to the feed.
                ScreenEntry.FEED -> FIRST_TAB
            }
            val onTab = stacks.selected == tab
            guard.leaveForRequest(drop = { screenEntries?.consume() }) {
                stacks.onTabTap(tab)
                if (onTab) {
                    screenEntries?.consume()
                    if (screen == ScreenEntry.PACE) navigators[tab].navigateTo(AnalyticsPaceRoute())
                }
            }
        }
        CompositionLocalProvider(LocalLeaveGuard provides guard, LocalShellSnackbar provides shellSnackbar) {
            MtShortcutRoot(enabled = wide) {
                MtShortcuts(enabled = wide) { shortcut ->
                    when (val key = shellKey(shortcut, sidebar)) {
                        null -> return@MtShortcuts false
                        ShellKey.NewLine -> newLine()
                        ShellKey.Undo -> scope.launch { undo.undoLast() }
                        is ShellKey.Section -> openSection(key.index)
                    }
                    true
                }
                MtShortcuts(enabled = wide) { shortcut ->
                    overlayKey(shortcut, sidebar)?.also { mtLayerOpening(); overlays.show(it) } != null
                }
                Row(Modifier.fillMaxSize()) {
                    if (sidebar) {
                        val sync by koinViewModel<SyncButtonViewModel>().state.collectAsState()
                        val account by feedRequests.account.collectAsState()
                        MtSidebar(
                            items = navItems,
                            selectedIndex = stacks.selected,
                            onSelect = ::openSection,
                            actionText = "Новая операция",
                            onAction = ::newOperation,
                            groups = sidebarAccounts(account.takeIf { onFeed }, ::openAccount),
                            sync = rememberSidebarSync(sync) { actions.more(MoreTab.Settings) },
                        )
                    }
                    Scaffold(
                        modifier = Modifier.weight(1f).then(
                            if (sidebar) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier,
                        ),
                        bottomBar = {
                            if (!wide && showsNavigation) {
                                MtNavigationBar(items = navItems, selectedIndex = stacks.selected, onSelect = ::openSection)
                            }
                        },
                        containerColor = MonetaTheme.colors.surface,
                        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                    ) { padding ->
                        Box(Modifier.padding(padding).consumeWindowInsets(padding).windowInsetsPadding(WindowInsets.safeDrawing)) {
                            tabStates.SaveableStateProvider(stacks.selected) {
                                AppNavHost(stacks.current, navigator, startDestination = tabs[stacks.selected].route, openAccount, openCategory)
                            }
                            val fab = showFab && !wide
                            if (fab) {
                                MtFab(
                                    onClick = { navigator.navigateTo(OperationEditorRoute()) },
                                    contentDescription = "Новая операция",
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
                                )
                            }
                            // Beside the «+», which stays where it is.
                            val besideFab = fab || ownFabBeside && !wide
                            SnackbarHost(shellSnackbar, Modifier.align(Alignment.BottomCenter)) {
                                Snackbar(
                                    it,
                                    Modifier.padding(
                                        start = if (besideFab) 16.dp else 12.dp,
                                        end = if (besideFab) 88.dp else 12.dp,
                                        bottom = if (liftSnackbar) 88.dp else 16.dp,
                                    ),
                                    shape = MtShapes.xs,
                                    containerColor = MonetaTheme.colors.inverseSurface,
                                    contentColor = MonetaTheme.colors.inverseOnSurface,
                                    actionColor = MonetaTheme.colors.inversePrimary,
                                )
                            }
                            if (wide) {
                                val barShown by feedRequests.barShown.collectAsState()
                                // Beside the card of a form: over it the message would lie on its keys and buttons. A form on the
                                // whole screen has no side panel: above its buttons and its question.
                                val beside = sidebar && guard.formOpen
                                val end = if (beside) FORM_CARD + 16.dp else 20.dp
                                val bottom = when {
                                    barShown && onFeed -> 84.dp
                                    beside -> 20.dp
                                    guard.asking -> 124.dp
                                    guard.formOpen -> 74.dp
                                    else -> 20.dp
                                }
                                MtUndoToast(
                                    undo,
                                    Modifier.align(Alignment.BottomEnd).padding(start = 20.dp, top = 20.dp, end = end, bottom = bottom),
                                )
                            }
                            if (wide) ShellOverlays(overlays, actions)
                        }
                    }
                }
            }
        }
        UpdateSheetHost()
    }
}
