package app.moneta.core.model.repository

import app.moneta.core.model.budget.BudgetSettings
import app.moneta.core.model.money.CurrencyCode
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.YearMonth
import kotlin.time.Instant

interface SettingsRepository {
    fun observeBudgetSettings(): Flow<BudgetSettings>
    suspend fun setMainCurrency(currency: CurrencyCode)
    suspend fun setBudgetStartMonth(month: YearMonth)

    /** When the last import finished; `null` if there was none. Written by the import. */
    fun observeLastImportAt(): Flow<Instant?>
    suspend fun setLastImportAt(at: Instant)
}
