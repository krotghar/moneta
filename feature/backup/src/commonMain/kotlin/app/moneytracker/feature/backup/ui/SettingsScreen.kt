package app.moneytracker.feature.backup.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.navigation.CategoriesRoute
import app.moneytracker.core.navigation.CurrenciesRoute
import app.moneytracker.core.navigation.ImportRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.backup.settings.BackupViewModel
import app.moneytracker.feature.backup.settings.SettingsUiState
import app.moneytracker.feature.backup.settings.SettingsViewModel
import app.moneytracker.feature.backup.settings.ThemeMode
import app.moneytracker.feature.backup.ui.format.categoriesSubtitle
import app.moneytracker.feature.backup.ui.format.currencyLabel
import app.moneytracker.feature.backup.ui.format.importSubtitle
import app.moneytracker.feature.backup.ui.format.ratesSubtitle
import app.moneytracker.feature.backup.ui.format.themeModeLabel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Clock

/** Root of the "More" tab: stateful wrapper that wires the view models. */
@Composable
internal fun SettingsScreen(navigator: Navigator) {
    val settingsViewModel = koinViewModel<SettingsViewModel>()
    val backup = koinViewModel<BackupViewModel>()
    val settings by settingsViewModel.state.collectAsState()
    val timeZone = remember { TimeZone.currentSystemDefault() }
    val today = remember { Clock.System.now().toLocalDateTime(timeZone).date }
    SettingsContent(
        settings = settings,
        timeZone = timeZone,
        today = today,
        onOpenCategories = { navigator.navigateTo(CategoriesRoute) },
        onOpenImport = { navigator.navigateTo(ImportRoute) },
        onOpenCurrencies = { navigator.navigateTo(CurrenciesRoute) },
        onSelectMainCurrency = settingsViewModel::setMainCurrency,
        onSelectThemeMode = settingsViewModel::setThemeMode,
        backupSection = { BackupSection(backup) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsContent(
    settings: SettingsUiState,
    timeZone: TimeZone,
    today: LocalDate,
    onOpenCategories: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenCurrencies: () -> Unit,
    onSelectMainCurrency: (CurrencyCode) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    backupSection: @Composable () -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    val loaded = settings as? SettingsUiState.Loaded
    var currencySheetVisible by rememberSaveable { mutableStateOf(false) }
    var pendingCurrency by rememberSaveable { mutableStateOf<String?>(null) }
    var themeSheetVisible by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = colors.surface,
        topBar = {
            TopAppBar(
                title = { Text("Ещё", style = MoneyTrackerTheme.typography.headlineSmall) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState()).padding(bottom = Spacing.space4)) {
            SectionCaption("Данные", first = true)
            SettingsRow(
                icon = "category",
                title = "Категории и метки",
                subtitle = loaded?.let { categoriesSubtitle(it.categoryCount, it.tagCount) },
                onClick = onOpenCategories,
            )
            SettingsRow(
                icon = "move_to_inbox",
                title = "Импорт из Дзен-мани",
                subtitle = loaded?.let { importSubtitle(it.lastImportAt, timeZone, today) },
                onClick = onOpenImport,
            )
            SectionCaption("Бюджет и валюты")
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
            SettingsRow(
                icon = "sync",
                title = "Курсы валют",
                subtitle = loaded?.let { ratesSubtitle(it.ratesUpdatedAt, timeZone, today) },
                onClick = onOpenCurrencies,
            )
            SectionCaption("Резервная копия")
            backupSection()
            SectionCaption("Вид")
            SettingsRow(
                icon = "contrast",
                title = "Тема",
                subtitle = loaded?.let { themeModeLabel(it.themeMode) },
                onClick = if (loaded != null) ({ themeSheetVisible = true }) else null,
            )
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
    if (loaded != null && themeSheetVisible) {
        ThemeSheet(
            selected = loaded.themeMode,
            onSelect = onSelectThemeMode,
            onDismiss = { themeSheetVisible = false },
        )
    }
}
