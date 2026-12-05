package app.moneta.feature.backup.settings

import app.moneta.core.model.account.Account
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
        /** The account a new operation starts from; `null` — there are no accounts. */
        val defaultAccount: Account? = null,
        /** Not archived accounts in the order of «Счета»: budget ones first, each group by name. */
        val accountOptions: List<Account> = emptyList(),
    ) : SettingsUiState {
        /** The main currency is chosen once. */
        val canChangeMainCurrency: Boolean get() = mainCurrency == null
    }
}
