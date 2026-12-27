package app.moneta.app.more

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.moneta.app.palette.ShellOverlay
import app.moneta.app.palette.ShellOverlayState
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.MtTabStrip
import app.moneta.core.navigation.Navigator
import app.moneta.feature.backup.wide.SettingsSection
import app.moneta.feature.categories.wide.CategoriesSection
import app.moneta.feature.categories.wide.PayeesSection
import app.moneta.feature.currency.wide.CurrencySection
import app.moneta.feature.operations.recurring.wide.RecurringSection
import app.moneta.feature.sync.wide.FamilySection
import org.koin.compose.koinInject

/** «Ещё» of a wide window: one screen with tabs, each a section of its own module. */
@Composable
internal fun MoreHost(navigator: Navigator) {
    var selected by rememberSaveable { mutableIntStateOf(MoreTab.Categories.ordinal) }
    val requests = koinInject<MoreRequests>()
    val requested by requests.pending.collectAsState()
    // Whoever asked has already asked about unsaved text.
    LaunchedEffect(requested) { requests.take()?.let { selected = it.ordinal } }
    val guard = LocalLeaveGuard.current
    val overlays = koinInject<ShellOverlayState>()
    fun select(index: Int) {
        if (index == selected) return
        if (guard == null) selected = index else guard.leave { selected = index }
    }
    val header: MtSectionHeaderSlot = { actions ->
        MtSectionHeader(
            title = "Ещё",
            middle = { MtTabStrip(MoreTab.entries.map { it.title }, selected, ::select) },
            actions = actions,
        )
    }
    val tabStates = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize()) {
        tabStates.SaveableStateProvider(selected) {
            when (MoreTab.entries[selected]) {
                MoreTab.Categories -> CategoriesSection(header)
                MoreTab.Recurring -> RecurringSection(header)
                MoreTab.Payees -> PayeesSection(header)
                MoreTab.Currencies -> CurrencySection(header)
                MoreTab.Settings -> SettingsSection(
                    header = header,
                    navigator = navigator,
                    onShowKeys = { overlays.show(ShellOverlay.Help) },
                    family = { FamilySection() },
                )
            }
        }
    }
}
