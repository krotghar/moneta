package app.moneta.feature.backup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.RowProgress
import app.moneta.core.model.common.RowTone
import app.moneta.core.model.common.SyncSummaryLine
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.navigation.BackupRoute
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.CurrencyCalculatorRoute
import app.moneta.core.navigation.CurrenciesRoute
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.PayeesRoute
import app.moneta.core.navigation.RecurringRoute
import app.moneta.core.navigation.SyncRoute
import app.moneta.feature.backup.di.backupFilesOnPlatform
import app.moneta.feature.backup.di.signInApprovalOnPlatform
import app.moneta.feature.backup.di.zenmoneyImportOnPlatform
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.MoreLines
import app.moneta.feature.backup.settings.SettingsUiState
import app.moneta.feature.backup.settings.SettingsViewModel
import app.moneta.feature.backup.settings.ThemeMode
import app.moneta.feature.backup.ui.format.categoriesSubtitle
import app.moneta.feature.backup.ui.format.colorSourceLabel
import app.moneta.feature.backup.ui.format.currencyLabel
import app.moneta.feature.backup.ui.format.importSubtitle
import app.moneta.feature.backup.ui.format.ratesSubtitle
import app.moneta.feature.backup.ui.format.themeModeLabel
import app.moneta.feature.reminders.rememberNotificationsBlocked
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Clock

/** Subtitles of the «Ещё» rows that summarise other screens; `null` — not read yet. */
internal data class MoreRowLines(val recurring: String?, val payees: String?, val backup: String?)

/** Root of the "More" tab: stateful wrapper that wires the view models. */
@Composable
internal fun SettingsScreen(navigator: Navigator) {
    val settingsViewModel = koinViewModel<SettingsViewModel>()
    val settings by settingsViewModel.state.collectAsState()
    val updateRow by settingsViewModel.updateRow.collectAsState()
    val syncLine by settingsViewModel.syncLine.collectAsState()
    val reminderEnabled by settingsViewModel.reminderEnabled.collectAsState()
    val reportAvailable by settingsViewModel.reportAvailable.collectAsState()
    val reportBusy by settingsViewModel.reportBusy.collectAsState()
    val signInIdentity by settingsViewModel.signInIdentity.collectAsState()
    val webSignInMember by settingsViewModel.webSignInMember.collectAsState()
    val connectorSignInMember by settingsViewModel.connectorSignInMember.collectAsState()
    val recurringLine by settingsViewModel.recurringLine.collectAsState()
    val payeesLine by settingsViewModel.payeesLine.collectAsState()
    val lastExport by settingsViewModel.lastExport.collectAsState()
    LifecycleResumeEffect(settingsViewModel) {
        settingsViewModel.refreshLastExport()
        onPauseOrDispose {}
    }
    val uriHandler = LocalUriHandler.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(settingsViewModel) {
        settingsViewModel.openUrl.collect { url ->
            if (runCatching { uriHandler.openUri(url) }.isFailure) snackbar.showSnackbar("Не нашлось браузера, чтобы открыть форму")
        }
    }
    var signInVisible by rememberSaveable { mutableStateOf(false) }
    val identity = signInIdentity
    if (signInVisible && identity != null) {
        ReportSignInDialog(
            identity = identity,
            approve = settingsViewModel::approveSignIn,
            onDismiss = { signInVisible = false },
        )
    }
    var webSignInVisible by rememberSaveable { mutableStateOf(false) }
    val webMember = webSignInMember
    if (webSignInVisible && webMember != null) {
        WebSignInDialog(
            member = webMember,
            inspect = settingsViewModel::inspectWebSignIn,
            approve = settingsViewModel::approveWebSignIn,
            onDismiss = { webSignInVisible = false },
        )
    }
    var connectorSignInVisible by rememberSaveable { mutableStateOf(false) }
    val connectorMember = connectorSignInMember
    if (connectorSignInVisible && connectorMember != null) {
        ConnectorSignInDialog(
            member = connectorMember,
            inspect = settingsViewModel::inspectConnectorSignIn,
            approve = settingsViewModel::approveConnectorSignIn,
            onDismiss = { connectorSignInVisible = false },
        )
    }
    val timeZone = remember { TimeZone.currentSystemDefault() }
    val today = remember { Clock.System.now().toLocalDateTime(timeZone).date }
    SettingsContent(
        settings = settings,
        updateRow = updateRow,
        syncLine = syncLine,
        onUpdateRowClick = settingsViewModel::onUpdateRowClick,
        onReportProblem = if (reportAvailable) settingsViewModel::onReportProblem else null,
        reportBusy = reportBusy,
        onSignInToSite = if (signInApprovalOnPlatform && reportAvailable && signInIdentity != null) ({ signInVisible = true }) else null,
        snackbar = snackbar,
        timeZone = timeZone,
        today = today,
        onOpenCategories = { navigator.navigateTo(CategoriesRoute) },
        onOpenImport = if (zenmoneyImportOnPlatform) ({ navigator.navigateTo(ImportRoute) }) else null,
        onOpenCurrencies = { navigator.navigateTo(CurrenciesRoute) },
        onOpenSync = { navigator.navigateTo(SyncRoute) },
        onSelectMainCurrency = settingsViewModel::setMainCurrency,
        onSelectDefaultAccount = settingsViewModel::setDefaultAccount,
        onSelectThemeMode = settingsViewModel::setThemeMode,
        onSelectColorSource = settingsViewModel::setColorSource,
        lines = MoreRowLines(
            recurring = recurringLine,
            payees = payeesLine,
            backup = MoreLines.backup(lastExport, timeZone, today),
        ),
        onOpenRecurring = { navigator.navigateTo(RecurringRoute) },
        onOpenPayees = { navigator.navigateTo(PayeesRoute) },
        onOpenCalculator = { navigator.navigateTo(CurrencyCalculatorRoute) },
        onOpenBackup = if (backupFilesOnPlatform) ({ navigator.navigateTo(BackupRoute) }) else null,
        reminderEnabled = reminderEnabled,
        onReminderChange = settingsViewModel::setReminderEnabled,
        onSignInToWeb = if (signInApprovalOnPlatform && webSignInMember != null) ({ webSignInVisible = true }) else null,
        onConnectAssistant = if (signInApprovalOnPlatform && connectorSignInMember != null) ({ connectorSignInVisible = true }) else null,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsContent(
    settings: SettingsUiState,
    updateRow: AppUpdateRow?,
    syncLine: SyncSummaryLine?,
    onUpdateRowClick: () -> Unit,
    onReportProblem: (() -> Unit)?,
    reportBusy: Boolean,
    onSignInToSite: (() -> Unit)?,
    snackbar: SnackbarHostState,
    timeZone: TimeZone,
    today: LocalDate,
    onOpenCategories: () -> Unit,
    onOpenImport: (() -> Unit)?,
    onOpenCurrencies: () -> Unit,
    onOpenSync: () -> Unit,
    onSelectMainCurrency: (CurrencyCode) -> Unit,
    onSelectDefaultAccount: (AccountId) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectColorSource: (ColorSource) -> Unit,
    lines: MoreRowLines,
    onOpenRecurring: () -> Unit,
    onOpenPayees: () -> Unit,
    onOpenCalculator: () -> Unit,
    onOpenBackup: (() -> Unit)?,
    reminderEnabled: Boolean? = null,
    onReminderChange: (Boolean) -> Unit = {},
    onSignInToWeb: (() -> Unit)? = null,
    onConnectAssistant: (() -> Unit)? = null,
) {
    val colors = MonetaTheme.colors
    val loaded = settings as? SettingsUiState.Loaded
    var currencySheetVisible by rememberSaveable { mutableStateOf(false) }
    var pendingCurrency by rememberSaveable { mutableStateOf<String?>(null) }
    var themeSheetVisible by rememberSaveable { mutableStateOf(false) }
    var accountSheetVisible by rememberSaveable { mutableStateOf(false) }
    var colorSheetVisible by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = colors.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Ещё", style = MonetaTheme.typography.headlineSmall) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState()).padding(bottom = Spacing.space4)) {
            val pinnedUpdate = updateRow?.takeIf { it.badge }
            if (pinnedUpdate != null) {
                Column(Modifier.background(colors.surfaceContainerHigh)) { UpdateRow(pinnedUpdate, onUpdateRowClick) }
            }
            SectionCaption("Бюджет", first = pinnedUpdate == null)
            SettingsRow(
                icon = "category",
                title = "Категории и группы",
                subtitle = loaded?.let { categoriesSubtitle(it.categoryCount, it.tagCount) },
                onClick = onOpenCategories,
            )
            SettingsRow(
                icon = "event_repeat",
                title = "Регулярные платежи",
                subtitle = lines.recurring,
                onClick = onOpenRecurring,
            )
            SettingsRow(
                icon = "storefront",
                title = "Получатели",
                subtitle = lines.payees,
                onClick = onOpenPayees,
            )
            SectionCaption("Инструменты")
            SettingsRow(
                icon = "calculate",
                title = "Калькулятор валют",
                subtitle = "сколько это в другой валюте",
                onClick = onOpenCalculator,
            )
            SettingsRow(
                icon = "sync",
                title = "Курсы валют",
                subtitle = loaded?.let { ratesSubtitle(it.ratesUpdatedAt, timeZone, today) },
                onClick = onOpenCurrencies,
            )
            SettingsRow(
                icon = "account_balance_wallet",
                title = "Счёт по умолчанию",
                subtitle = loaded?.let { it.defaultAccount?.name ?: "нет счетов" },
                onClick = if (loaded != null && loaded.accountOptions.isNotEmpty()) ({ accountSheetVisible = true }) else null,
            )
            SectionCaption("Семья")
            SettingsRow(
                icon = "group",
                title = "Синхронизация",
                subtitle = syncLine?.text ?: "Не подключено · общий бюджет с семьёй",
                subtitleIcon = syncLine?.icon,
                subtitleColor = syncLine?.tone?.color(),
                onClick = onOpenSync,
            )
            if (onSignInToWeb != null) {
                SettingsRow(
                    icon = "computer",
                    title = "Войти в веб-версию",
                    subtitle = "moneta на компьютере — по коду из браузера",
                    onClick = onSignInToWeb,
                )
            }
            if (onConnectAssistant != null) {
                SettingsRow(
                    icon = "smart_toy",
                    title = "Подключить Claude или Gemini",
                    subtitle = "бюджет в чате — по коду со страницы",
                    onClick = onConnectAssistant,
                )
            }
            if (reminderEnabled != null) {
                val blocked = rememberNotificationsBlocked()
                SectionCaption("Уведомления")
                SettingsRow(
                    icon = "notifications",
                    title = "Ждут «Провести»",
                    subtitle = if (reminderEnabled && blocked) {
                        "Уведомления запрещены в системе"
                    } else {
                        "Раз в день, около 10:00, если есть неподтверждённые"
                    },
                    onClick = { onReminderChange(!reminderEnabled) },
                    trailing = { Switch(checked = reminderEnabled, onCheckedChange = null) },
                )
            }
            SectionCaption("Вид")
            SettingsRow(
                icon = "contrast",
                title = "Тема",
                subtitle = loaded?.let { themeModeLabel(it.themeMode) },
                onClick = if (loaded != null) ({ themeSheetVisible = true }) else null,
            )
            if (loaded != null && loaded.dynamicColorAvailable) {
                SettingsRow(
                    icon = "palette",
                    title = "Цвета",
                    subtitle = colorSourceLabel(loaded.colorSource),
                    onClick = { colorSheetVisible = true },
                )
            }
            SectionCaption("Данные")
            if (onOpenBackup != null) {
                SettingsRow(
                    icon = "backup",
                    title = "Резервная копия",
                    subtitle = lines.backup,
                    onClick = onOpenBackup,
                )
            }
            if (onOpenImport != null) {
                SettingsRow(
                    icon = "move_to_inbox",
                    title = "Импорт из Дзен-мани",
                    subtitle = loaded?.let { importSubtitle(it.lastImportAt, timeZone, today) },
                    onClick = onOpenImport,
                )
            }
            SettingsRow(
                icon = "currency_exchange",
                title = "Основная валюта",
                subtitle = when {
                    loaded == null -> null
                    loaded.canChangeMainCurrency -> "конверты, «Свободные», итоги и отчёты"
                    else -> "задаётся один раз"
                },
                onClick = if (loaded != null && loaded.canChangeMainCurrency) ({ currencySheetVisible = true }) else null,
                trailing = loaded?.let {
                    {
                        CurrencyTrailing(
                            label = it.mainCurrency?.let(::currencyLabel) ?: "не выбрана",
                            enabled = it.canChangeMainCurrency,
                        )
                    }
                },
            )
            val appUpdate = updateRow?.takeIf { !it.badge }
            if (appUpdate != null || onReportProblem != null) {
                SectionCaption("Приложение")
                if (appUpdate != null) UpdateRow(appUpdate, onUpdateRowClick)
                if (onReportProblem != null) {
                    SettingsRow(
                        icon = "bug_report",
                        title = "Сообщить о проблеме",
                        subtitle = "Откроется форма в браузере",
                        onClick = if (reportBusy) null else onReportProblem,
                        trailing = if (reportBusy) ({ CircularProgressIndicator(Modifier.size(24.dp), color = colors.primary) }) else null,
                    )
                }
                if (onSignInToSite != null) {
                    SettingsRow(
                        icon = "login",
                        title = "Войти на сайт",
                        subtitle = "Отчёты с компьютера — по коду с сайта",
                        onClick = onSignInToSite,
                    )
                }
            }
        }
    }
    if (loaded != null && currencySheetVisible) {
        MainCurrencySheet(
            options = loaded.currencyOptions,
            onSelect = { pendingCurrency = it.value },
            onDismiss = { currencySheetVisible = false },
        )
    }
    pendingCurrency?.let { code ->
        val currency = CurrencyCode(code)
        MainCurrencyConfirmDialog(
            currency = currency,
            onConfirm = {
                onSelectMainCurrency(currency)
                pendingCurrency = null
            },
            onCancel = { pendingCurrency = null },
        )
    }
    if (loaded != null && accountSheetVisible) {
        OptionSheet(
            title = "Счёт по умолчанию",
            hint = "С него начинается новая операция. Другой счёт на вводе — только для этой операции",
            options = loaded.accountOptions.map { it.id to it.name },
            selected = loaded.defaultAccount?.id,
            onSelect = onSelectDefaultAccount,
            onDismiss = { accountSheetVisible = false },
        )
    }
    if (loaded != null && themeSheetVisible) {
        ThemeSheet(
            selected = loaded.themeMode,
            onSelect = onSelectThemeMode,
            onDismiss = { themeSheetVisible = false },
        )
    }
    if (loaded != null && colorSheetVisible) {
        ColorSourceSheet(
            selected = loaded.colorSource,
            onSelect = onSelectColorSource,
            onDismiss = { colorSheetVisible = false },
        )
    }
}

@Composable
private fun RowTone.color(): Color = when (this) {
    RowTone.Normal -> MonetaTheme.colors.onSurfaceVariant
    RowTone.Primary -> MonetaTheme.colors.primary
    RowTone.Error -> MonetaTheme.colors.error
}

@Composable
private fun UpdateRow(row: AppUpdateRow, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val action = row.action
    SettingsRow(
        icon = "system_update",
        title = row.title,
        subtitle = row.subtitle,
        subtitleIcon = row.subtitleIcon,
        subtitleColor = row.tone.color(),
        badge = row.badge,
        onClick = if (row.clickable) onClick else null,
        trailing = when {
            row.busy -> ({ CircularProgressIndicator(Modifier.size(24.dp), color = colors.primary) })
            action != null -> ({ CurrencyTrailing(action) })
            else -> null
        },
        below = row.progress?.let { progress ->
            {
                val bar = Modifier.fillMaxWidth().padding(top = Spacing.space2)
                when (progress) {
                    is RowProgress.Determinate -> LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = bar,
                        color = colors.primary,
                        trackColor = colors.surfaceContainerHighest,
                    )
                    RowProgress.Indeterminate -> LinearProgressIndicator(
                        modifier = bar,
                        color = colors.primary,
                        trackColor = colors.surfaceContainerHighest,
                    )
                }
            }
        },
    )
}
