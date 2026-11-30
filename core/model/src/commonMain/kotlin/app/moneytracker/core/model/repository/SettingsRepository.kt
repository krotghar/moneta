package app.moneytracker.core.model.repository

import app.moneytracker.core.model.budget.BudgetSettings
import app.moneytracker.core.model.money.CurrencyCode
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.YearMonth

interface SettingsRepository {
    fun observeBudgetSettings(): Flow<BudgetSettings>
    suspend fun setMainCurrency(currency: CurrencyCode)
    suspend fun setBudgetStartMonth(month: YearMonth)
}
