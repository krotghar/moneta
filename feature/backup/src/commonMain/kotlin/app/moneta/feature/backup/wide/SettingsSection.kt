package app.moneta.feature.backup.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.MtSettingLine
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.RowProgress
import app.moneta.core.model.common.RowTone
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.navigation.BackupRoute
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.backup.di.backupFilesOnPlatform
import app.moneta.feature.backup.di.signInApprovalOnPlatform
import app.moneta.feature.backup.di.zenmoneyImportOnPlatform
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.MoreLines
import app.moneta.feature.backup.settings.SettingsUiState
import app.moneta.feature.backup.settings.SettingsViewModel
import app.moneta.feature.backup.settings.ThemeMode
import app.moneta.feature.backup.ui.MainCurrencyConfirmDialog
import app.moneta.feature.backup.ui.MainCurrencySheet
import app.moneta.feature.backup.ui.format.currencyLabel
import app.moneta.feature.backup.ui.format.importSubtitle
import app.moneta.feature.backup.ui.settingsHost
import app.moneta.feature.reminders.rememberNotificationsBlocked
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Clock

/** Settings of a wide window; [family] is the block of sync and family members. */
@Composable
fun SettingsSection(header: MtSectionHeaderSlot, navigator: Navigator, onShowKeys: () -> Unit, family: @Composable () -> Unit) {
    val viewModel = koinViewModel<SettingsViewModel>()
    val settings by viewModel.state.collectAsState()
    val updateRow by viewModel.updateRow.collectAsState()
    val reminderEnabled by viewModel.reminderEnabled.collectAsState()
    val reportAvailable by viewModel.reportAvailable.collectAsState()
    val reportBusy by viewModel.reportBusy.collectAsState()
    val lastExport by viewModel.lastExport.collectAsState()
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshLastExport()
        onPauseOrDispose {}
    }
    val snackbar = remember { SnackbarHostState() }
    val signIns = settingsHost(viewModel, snackbar)
    val timeZone = remember { TimeZone.currentSystemDefault() }
    val today = remember { Clock.System.now().toLocalDateTime(timeZone).date }
    val platform = SettingsPlatform(
        backupFiles = backupFilesOnPlatform,
        zenmoneyImport = zenmoneyImportOnPlatform,
        signInApproval = signInApprovalOnPlatform,
        touch = LocalTouchInput.current,
    )
    val colors = MonetaTheme.colors
    val loaded = settings as? SettingsUiState.Loaded
    var pendingCurrency by rememberSaveable { mutableStateOf<String?>(null) }
    var currencySheetVisible by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            header {}
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
                settingsRows(platform, settings, updateRow, reminderEnabled, reportAvailable, signIns).forEach { row ->
                    when (row) {
                        SettingsRowKind.PinnedUpdate, SettingsRowKind.Update ->
                            updateRow?.let { UpdateLine(it, viewModel::onUpdateRowClick) }
                        SettingsRowKind.Theme -> MtSettingLine("Тема", "Меняется сразу, без окна") {
                            if (loaded != null) {
                                MtSegmentedButton(
                                    options = listOf("Как в системе", "Светлая", "Тёмная"),
                                    selectedIndex = ThemeMode.entries.indexOf(loaded.themeMode),
                                    onSelect = { viewModel.setThemeMode(ThemeMode.entries[it]) },
                                    modifier = Modifier.width(360.dp),
                                    widthByContent = true,
                                )
                            }
                        }
                        SettingsRowKind.Colors -> if (loaded != null) {
                            MtSettingLine("Цвета", null) {
                                MtSegmentedButton(
                                    options = listOf("Как обои", "moneta"),
                                    selectedIndex = ColorSource.entries.indexOf(loaded.colorSource),
                                    onSelect = { viewModel.setColorSource(ColorSource.entries[it]) },
                                    modifier = Modifier.width(240.dp),
                                )
                            }
                        }
                        SettingsRowKind.DefaultAccount -> MtSettingLine("Счёт по умолчанию", "Подставляется в новую операцию") {
                            if (loaded != null) DefaultAccountPicker(loaded, viewModel)
                        }
                        SettingsRowKind.MainCurrency -> MtSettingLine("Основная валюта", "Выбирается один раз") {
                            val main = loaded?.mainCurrency
                            if (main != null) {
                                Value(currencyLabel(main))
                            } else if (loaded != null) {
                                Action("Выбрать") { currencySheetVisible = true }
                            }
                        }
                        SettingsRowKind.Keys -> MtSettingLine("Сочетания клавиш", "Полный список открывается клавишей «?»") {
                            Action("Показать", onShowKeys)
                        }
                        SettingsRowKind.Reminder -> reminderEnabled?.let { enabled ->
                            val blocked = rememberNotificationsBlocked()
                            MtSettingLine(
                                "Уведомления",
                                if (enabled && blocked) {
                                    "Уведомления запрещены в системе"
                                } else {
                                    "Раз в день, около 10:00, если есть неподтверждённые"
                                },
                            ) {
                                Switch(checked = enabled, onCheckedChange = viewModel::setReminderEnabled)
                            }
                        }
                        SettingsRowKind.Backup -> MtSettingLine("Резервная копия", MoreLines.backup(lastExport, timeZone, today)) {
                            Action("Открыть") { navigator.navigateTo(BackupRoute) }
                        }
                        SettingsRowKind.Import -> MtSettingLine(
                            "Импорт из Дзен-мани",
                            loaded?.let { importSubtitle(it.lastImportAt, timeZone, today) },
                        ) {
                            Action("Открыть") { navigator.navigateTo(ImportRoute) }
                        }
                        SettingsRowKind.WebSignIn -> MtSettingLine("Войти в веб-версию", "moneta на компьютере — по коду из браузера") {
                            signIns.toWeb?.let { Action("Войти", it) }
                        }
                        SettingsRowKind.Assistant -> MtSettingLine("Подключить Claude или Gemini", "бюджет в чате — по коду со страницы") {
                            signIns.assistant?.let { Action("Подключить", it) }
                        }
                        SettingsRowKind.SiteSignIn -> MtSettingLine("Войти на сайт", "Отчёты с компьютера — по коду с сайта") {
                            signIns.toSite?.let { Action("Войти", it) }
                        }
                        SettingsRowKind.AppCaption -> Text(
                            "Приложение",
                            style = MonetaTheme.typography.titleSmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
                        )
                        SettingsRowKind.Report -> MtSettingLine("Сообщить о проблеме", "Откроется форма в браузере") {
                            if (reportBusy) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = colors.primary)
                            } else {
                                Action("Открыть", viewModel::onReportProblem)
                            }
                        }
                        SettingsRowKind.Family -> Box(Modifier.padding(top = 18.dp)) { family() }
                        SettingsRowKind.PhoneNote -> Text(
                            "Резервная копия, импорт и уведомления настраиваются на телефоне.",
                            style = MonetaTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 560.dp))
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
                viewModel.setMainCurrency(currency)
                pendingCurrency = null
            },
            onCancel = { pendingCurrency = null },
        )
    }
}

@Composable
private fun Action(text: String, onClick: () -> Unit) = WideButton(text, onClick, style = WideButtonStyle.Outlined)

@Composable
private fun Value(text: String) {
    Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.labelLarge, color = MonetaTheme.colors.onSurfaceVariant)
}

@Composable
private fun DefaultAccountPicker(settings: SettingsUiState.Loaded, viewModel: SettingsViewModel) {
    if (settings.accountOptions.isEmpty()) {
        Value("нет счетов")
        return
    }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var expanded by remember { mutableStateOf(false) }
    WideButton(
        settings.defaultAccount?.name.orEmpty(),
        { expanded = !expanded },
        modifier = Modifier.widthIn(max = 280.dp).menuAnchor { anchor = it },
        style = WideButtonStyle.Outlined,
        icon = "account_balance_wallet",
    )
    if (expanded) {
        MtAnchoredMenu(
            anchor,
            settings.accountOptions.map { account ->
                MtMenuEntry.Item(account.name, selected = account.id == settings.defaultAccount?.id) {
                    viewModel.setDefaultAccount(account.id)
                }
            },
            { expanded = false },
        )
    }
}

@Composable
private fun UpdateLine(row: AppUpdateRow, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val action = row.action
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        MtSettingLine(
            row.title,
            row.subtitle,
            subtitleColor = when (row.tone) {
                RowTone.Normal -> null
                RowTone.Primary -> colors.primary
                RowTone.Error -> colors.error
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (row.badge) Box(Modifier.size(8.dp).background(colors.error, CircleShape))
                when {
                    row.busy -> CircularProgressIndicator(Modifier.size(24.dp), color = colors.primary)
                    row.clickable -> Action(action ?: "Открыть", onClick)
                    action != null -> Value(action)
                }
            }
        }
        row.progress?.let { progress ->
            val bar = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            when (progress) {
                is RowProgress.Determinate -> LinearProgressIndicator(progress = { progress.fraction }, modifier = bar)
                RowProgress.Indeterminate -> LinearProgressIndicator(modifier = bar)
            }
        }
    }
}
