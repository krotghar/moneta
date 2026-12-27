package app.moneta.feature.backup.wide

import app.moneta.core.model.common.AppUpdateRow
import app.moneta.feature.backup.settings.SettingsUiState
import app.moneta.feature.backup.ui.SignInActions
import app.moneta.feature.backup.wide.SettingsRowKind.AppCaption
import app.moneta.feature.backup.wide.SettingsRowKind.Assistant
import app.moneta.feature.backup.wide.SettingsRowKind.Backup
import app.moneta.feature.backup.wide.SettingsRowKind.DefaultAccount
import app.moneta.feature.backup.wide.SettingsRowKind.Family
import app.moneta.feature.backup.wide.SettingsRowKind.Import
import app.moneta.feature.backup.wide.SettingsRowKind.Keys
import app.moneta.feature.backup.wide.SettingsRowKind.MainCurrency
import app.moneta.feature.backup.wide.SettingsRowKind.PhoneNote
import app.moneta.feature.backup.wide.SettingsRowKind.Reminder
import app.moneta.feature.backup.wide.SettingsRowKind.Report
import app.moneta.feature.backup.wide.SettingsRowKind.SiteSignIn
import app.moneta.feature.backup.wide.SettingsRowKind.Theme
import app.moneta.feature.backup.wide.SettingsRowKind.WebSignIn
import kotlin.test.Test
import kotlin.test.assertEquals

private val web = SettingsPlatform(backupFiles = false, zenmoneyImport = false, signInApproval = false, touch = false)
private val tablet = SettingsPlatform(backupFiles = true, zenmoneyImport = true, signInApproval = true, touch = true)
private val desktop = tablet.copy(touch = false)

private val everySignIn = SignInActions(toSite = {}, toWeb = {}, assistant = {})

class SettingsRowsTest {

    @Test
    fun `WHEN shown in a web tab EXPECT no copies, import, reminders or sign-ins`() {
        // Prepare
        val expected = listOf(Theme, DefaultAccount, MainCurrency, Keys, AppCaption, Report, Family, PhoneNote)

        // Do
        val actual = settingsRows(web, SettingsUiState.Loading, updateRow = null, reminderEnabled = true, report = true, everySignIn)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN shown on a desktop EXPECT the data and sign-in rows`() {
        // Prepare
        val expected = listOf(
            Theme, DefaultAccount, MainCurrency, Keys, Backup, Import, WebSignIn, Assistant, SiteSignIn, Family,
        )

        // Do
        val actual = settingsRows(desktop, SettingsUiState.Loading, updateRow = null, reminderEnabled = null, report = false, everySignIn)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN shown under a finger with reminders EXPECT the switch and no keys`() {
        // Prepare
        val expected = listOf(Theme, DefaultAccount, MainCurrency, Reminder, Backup, Import, Family)
        val noSignIns = SignInActions(null, null, null)

        // Do
        val actual = settingsRows(tablet, SettingsUiState.Loading, updateRow = null, reminderEnabled = false, report = false, noSignIns)

        // Check
        assertEquals(expected, actual)
    }
}
