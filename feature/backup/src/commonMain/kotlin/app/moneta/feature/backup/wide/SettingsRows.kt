package app.moneta.feature.backup.wide

import app.moneta.core.model.common.AppUpdateRow
import app.moneta.feature.backup.settings.SettingsUiState
import app.moneta.feature.backup.ui.SignInActions

/** What the platform of a wide window can do; a web tab has none of the first three. */
internal data class SettingsPlatform(
    val backupFiles: Boolean,
    val zenmoneyImport: Boolean,
    val signInApproval: Boolean,
    val touch: Boolean,
)

internal enum class SettingsRowKind {
    PinnedUpdate, Theme, Colors, DefaultAccount, MainCurrency, Keys,
    Reminder, Backup, Import, WebSignIn, Assistant, SiteSignIn,
    AppCaption, Update, Report, Family, PhoneNote,
}

/** The lines of «Настройки» in the order they are shown. */
internal fun settingsRows(
    platform: SettingsPlatform,
    settings: SettingsUiState,
    updateRow: AppUpdateRow?,
    reminderEnabled: Boolean?,
    report: Boolean,
    signIns: SignInActions,
): List<SettingsRowKind> = buildList {
    if (updateRow?.badge == true) add(SettingsRowKind.PinnedUpdate)
    add(SettingsRowKind.Theme)
    if ((settings as? SettingsUiState.Loaded)?.dynamicColorAvailable == true) add(SettingsRowKind.Colors)
    add(SettingsRowKind.DefaultAccount)
    add(SettingsRowKind.MainCurrency)
    if (!platform.touch) add(SettingsRowKind.Keys)
    if (platform.backupFiles) {
        if (reminderEnabled != null) add(SettingsRowKind.Reminder)
        add(SettingsRowKind.Backup)
        if (platform.zenmoneyImport) add(SettingsRowKind.Import)
        if (platform.signInApproval) {
            if (signIns.toWeb != null) add(SettingsRowKind.WebSignIn)
            if (signIns.assistant != null) add(SettingsRowKind.Assistant)
            if (signIns.toSite != null) add(SettingsRowKind.SiteSignIn)
        }
    }
    val update = updateRow != null && !updateRow.badge
    if (update || report) add(SettingsRowKind.AppCaption)
    if (update) add(SettingsRowKind.Update)
    if (report) add(SettingsRowKind.Report)
    add(SettingsRowKind.Family)
    if (!platform.backupFiles) add(SettingsRowKind.PhoneNote)
}
