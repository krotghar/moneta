package app.moneta.feature.backup.settings

import app.moneta.core.model.money.CurrencyCode
import kotlin.time.Instant

sealed interface SettingsUiState {
    /** Nothing is read yet: the screen shows no values. */
    data object Loading : SettingsUiState

    data class Loaded(
        val mainCurrency: CurrencyCode?,
        val currencyOptions: List<CurrencyCode>,
        val categoryCount: Int,
        val tagCount: Int,
        val lastImportAt: Instant?,
        /** The newest update time among today's rates of the tracked currencies; `null` if there are none. */
        val ratesUpdatedAt: Instant?,
        val themeMode: ThemeMode,
        val colorSource: ColorSource,
        val dynamicColorAvailable: Boolean,
    ) : SettingsUiState {
        /** The main currency is chosen once. */
        val canChangeMainCurrency: Boolean get() = mainCurrency == null
    }
}
