package app.moneta.feature.backup.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.Money
import app.moneta.core.model.common.RowTone
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.SyncSummaryLine
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.backup.model.BackupError
import app.moneta.feature.backup.model.BackupInfo
import app.moneta.feature.backup.settings.BackupUiState
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.LastExport
import app.moneta.feature.backup.settings.MoreLines
import app.moneta.feature.backup.settings.SettingsUiState
import app.moneta.feature.backup.settings.ThemeMode
import app.moneta.feature.backup.ui.BackupContent
import app.moneta.feature.backup.ui.BackupSectionContent
import app.moneta.feature.backup.ui.ColorSourceSheet
import app.moneta.feature.backup.ui.MainCurrencyConfirmDialog
import app.moneta.feature.backup.ui.MainCurrencySheet
import app.moneta.feature.backup.ui.MoreRowLines
import app.moneta.feature.backup.ui.ThemeSheet
import app.moneta.feature.backup.ui.SettingsContent
import app.moneta.feature.backup.ui.SignInDialogContent
import app.moneta.core.designsystem.mapping.SignInDialogTexts
import app.moneta.feature.backup.ui.SignInStep
import app.moneta.core.designsystem.mapping.SignInCheck
import app.moneta.core.designsystem.mapping.connectorCheck
import app.moneta.core.designsystem.mapping.connectorSignInTexts
import app.moneta.core.designsystem.mapping.webConfirmText
import app.moneta.core.designsystem.mapping.webSignInTexts
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val WIDTH_DP = 390
private const val HEIGHT_DP = 844
private const val SCALE = 2f

private val timeZone = TimeZone.of("Asia/Yerevan")
private val today = LocalDate(2026, 11, 30)
private val lastExportAt = Instant.parse("2026-11-28T17:40:00Z")
private val amd = CurrencyCode("AMD")

private val importedAt = Instant.parse("2026-11-28T10:05:00Z")
private val eur = CurrencyCode("EUR")

private val sampleMeta = RecordMeta(importedAt, importedAt, null, AuthorId(Uuid.fromLongs(0, 1)))
private val ameria = Account(AccountId(Uuid.fromLongs(1, 1)), "Ameria Visa", AccountType.CARD, amd, true, false, Money(0, amd), today, null, null, sampleMeta)
private val cash = ameria.copy(id = AccountId(Uuid.fromLongs(1, 2)), name = "Наличные", type = AccountType.CASH)

private val sampleSettings = SettingsUiState.Loaded(
    mainCurrency = amd,
    currencyOptions = listOf(amd, eur, CurrencyCode("RUB"), CurrencyCode("USD")),
    categoryCount = 38,
    tagCount = 12,
    lastImportAt = importedAt,
    ratesUpdatedAt = Instant.parse("2026-11-30T05:00:00Z"),
    themeMode = ThemeMode.System,
    colorSource = ColorSource.Wallpaper,
    dynamicColorAvailable = false,
    defaultAccount = ameria,
    accountOptions = listOf(ameria, cash),
)

private val availableRow = AppUpdateRow(
    title = "Версия 0.1.9",
    subtitle = "Доступна версия 0.2.0",
    subtitleIcon = "new_releases",
    tone = RowTone.Primary,
    action = "Подробнее",
    busy = false,
    progress = null,
    badge = true,
    clickable = true,
)

@Composable
private fun BackupSectionSample(state: BackupUiState, lastExport: LastExport = LastExport.At(lastExportAt)) {
    BackupSectionContent(
        state = state,
        lastExport = lastExport,
        timeZone = timeZone,
        today = today,
        onExport = {},
        onRestore = {},
        onDismissStatus = {},
        onConfirmRestore = {},
        onCancelRestore = {},
    )
}

@Composable
private fun BackupSample(state: BackupUiState) {
    BackupContent(onBack = {}, backupSection = { BackupSectionSample(state) })
}

@Composable
private fun SettingsSample(
    settings: SettingsUiState = sampleSettings,
    lastExport: LastExport = LastExport.At(lastExportAt),
    updateRow: AppUpdateRow? = availableRow,
    syncLine: SyncSummaryLine? = SyncSummaryLine("Семья · 5 мин назад", "cloud_done", RowTone.Normal),
) {
    SettingsContent(
        settings = settings,
        updateRow = updateRow,
        syncLine = syncLine,
        onUpdateRowClick = {},
        onReportProblem = {},
        reportBusy = false,
        onSignInToSite = {},
        snackbar = remember { SnackbarHostState() },
        timeZone = timeZone,
        today = today,
        onOpenCategories = {},
        onOpenImport = {},
        onOpenCurrencies = {},
        onOpenSync = {},
        onSelectMainCurrency = {},
        onSelectDefaultAccount = {},
        onSelectThemeMode = {},
        onSelectColorSource = {},
        lines = MoreRowLines(
            recurring = "7 активных · ближайший — Жильё / Аренда, 10 дек",
            payees = "124 получателя · по частоте",
            backup = MoreLines.backup(lastExport, timeZone, today),
        ),
        onOpenRecurring = {},
        onOpenPayees = {},
        onOpenCalculator = {},
        onOpenBackup = {},
        onSignInToWeb = {},
        onConnectAssistant = {},
    )
}

@Composable
private fun SignInSample(texts: SignInDialogTexts, step: SignInStep, code: String = "", error: String? = null) {
    SettingsSample()
    SignInDialogContent(
        texts = texts, step = step, code = code, onCodeChange = {}, error = error, busy = false,
        onNext = {}, onAllow = {}, onDismiss = {},
    )
}

private fun connectorConfirmStep(client: String, redirectHost: String, assistant: String, recipient: String): SignInStep {
    val found = connectorCheck(ConnectorSignInCheck.Found(client, redirectHost, assistant, recipient), "Мама") as SignInCheck.Found
    return SignInStep.Confirm(found.confirmText, found.warning)
}

private val unsetCurrency = sampleSettings.copy(mainCurrency = null, lastImportAt = null)

private val snapshots: List<Pair<String, @Composable () -> Unit>> = listOf(
    "settings-idle" to { SettingsSample() },
    "settings-loading" to { SettingsSample(SettingsUiState.Loading) },
    "settings-currency-unset" to { SettingsSample(unsetCurrency) },
    "settings-theme-dark" to { SettingsSample(sampleSettings.copy(themeMode = ThemeMode.Dark)) },
    "settings-no-update" to { SettingsSample(updateRow = availableRow.copy(subtitle = "проверено сегодня, 10:12", badge = false, action = null, tone = RowTone.Normal)) },
    "settings-whole-tall" to { SettingsSample(updateRow = availableRow.copy(subtitle = "проверено сегодня, 10:12", badge = false, action = null, tone = RowTone.Normal)) },
    "settings-backup-never" to { SettingsSample(lastExport = LastExport.Never) },
    "backup-exporting" to { BackupSample(BackupUiState.Exporting) },
    "backup-exported" to { BackupSample(BackupUiState.Exported("moneta-backup-2026-11-30-1015.sqlite", lastExportAt)) },
    "backup-failed" to { BackupSample(BackupUiState.Failed(BackupError.NotABackup)) },
    "backup-restored" to { BackupSample(BackupUiState.Restored(lastExportAt)) },
    "backup-confirm" to { BackupSample(BackupUiState.ConfirmRestore(BackupInfo(lastExportAt, schemaVersion = 1, needsMigration = true))) },
    "currency-sheet" to {
        SettingsSample(unsetCurrency)
        MainCurrencySheet(options = unsetCurrency.currencyOptions, onSelect = {}, onDismiss = {})
    },
    "currency-confirm" to {
        SettingsSample(unsetCurrency)
        MainCurrencyConfirmDialog(currency = eur, onConfirm = {}, onCancel = {})
    },
    "theme-sheet" to {
        SettingsSample()
        ThemeSheet(selected = ThemeMode.System, onSelect = {}, onDismiss = {})
    },
    "settings-colors-row" to { SettingsSample(sampleSettings.copy(dynamicColorAvailable = true)) },
    "settings-colors-sheet" to {
        SettingsSample(sampleSettings.copy(dynamicColorAvailable = true))
        ColorSourceSheet(selected = ColorSource.Wallpaper, onSelect = {}, onDismiss = {})
    },
    "web-sign-in-code" to { SignInSample(webSignInTexts, SignInStep.Code, code = "K7M2QX") },
    "web-sign-in-code-error" to {
        SignInSample(webSignInTexts, SignInStep.Code, code = "K7M2QX", error = "Код не подошёл или устарел — обновите страницу в браузере и введите новый.")
    },
    "web-sign-in-confirm" to { SignInSample(webSignInTexts, SignInStep.Confirm(webConfirmText("Chrome · macOS", "Мама"))) },
    "web-sign-in-done" to { SignInSample(webSignInTexts, SignInStep.Done) },
    "connector-sign-in-code" to { SignInSample(connectorSignInTexts, SignInStep.Code) },
    "connector-sign-in-code-filled" to { SignInSample(connectorSignInTexts, SignInStep.Code, code = "K7M2QX") },
    "connector-sign-in-code-error" to {
        SignInSample(connectorSignInTexts, SignInStep.Code, code = "K7M2QX", error = connectorSignInTexts.error(SignInResult.NotFound))
    },
    "connector-sign-in-confirm" to {
        SignInSample(connectorSignInTexts, connectorConfirmStep("Claude", "claude.ai", "Claude", "Anthropic"))
    },
    "connector-sign-in-confirm-loopback" to {
        SignInSample(connectorSignInTexts, connectorConfirmStep("Claude Code", "localhost", "Claude", "Anthropic"))
    },
    "connector-sign-in-confirm-gemini" to {
        SignInSample(connectorSignInTexts, connectorConfirmStep("Gemini", "oauth-redirect.googleusercontent.com", "Gemini", "Google"))
    },
    "connector-sign-in-done" to { SignInSample(connectorSignInTexts, SignInStep.Done) },
    "backup-route" to { BackupContent(onBack = {}, backupSection = { BackupSectionSample(BackupUiState.Idle) }) },
)

/**
 * `./gradlew :feature:backup:run --args="snapshot <dir>"` renders every state of the screens in both themes to PNG;
 * a `-tall` one is twice as high, to show a whole long screen.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() != "snapshot") {
        println("Usage: snapshot <dir>")
        return
    }
    val dir = File(args.getOrElse(1) { "build/settings-snapshots" }).apply { mkdirs() }
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        snapshots.forEach { (name, snapshot) ->
            ImageComposeScene(
                width = (WIDTH_DP * SCALE).toInt(),
                height = ((if (name.endsWith("-tall")) 2 * HEIGHT_DP else HEIGHT_DP) * SCALE).toInt(),
                density = Density(SCALE),
            ) {
                MonetaTheme(darkTheme = dark) {
                    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) { snapshot() }
                }
            }.use { scene ->
                val bytes = scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                File(dir, "$name-$themeName.png").writeBytes(bytes)
            }
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}
