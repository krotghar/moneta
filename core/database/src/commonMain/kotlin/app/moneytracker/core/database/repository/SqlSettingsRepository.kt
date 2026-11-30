package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.internal.WriteScope
import app.moneytracker.core.model.budget.BudgetSettings
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.YearMonth
import kotlin.time.Instant
import app.moneytracker.core.database.Setting as SettingRow

internal class SqlSettingsRepository(
    private val database: MoneyTrackerDatabase,
    private val writer: RecordWriter,
    private val dispatcher: CoroutineDispatcher,
) : SettingsRepository {
    private val queries get() = database.settingQueries

    override fun observeBudgetSettings(): Flow<BudgetSettings> =
        queries.selectAllSettings().asFlow().mapToList(dispatcher).map { rows ->
            val values = rows.associate { it.key to it.value_ }
            BudgetSettings(
                mainCurrency = values[MAIN_CURRENCY]?.let { CurrencyCode(it) },
                startMonth = values[BUDGET_START_MONTH]?.let { YearMonth.parse(it) },
            )
        }

    override suspend fun setMainCurrency(currency: CurrencyCode) {
        writer.write { put(MAIN_CURRENCY, currency.value) }
    }

    override suspend fun setBudgetStartMonth(month: YearMonth) {
        writer.write { put(BUDGET_START_MONTH, month.toString()) }
    }

    override fun observeLastImportAt(): Flow<Instant?> =
        queries.selectAllSettings().asFlow().mapToList(dispatcher).map { rows ->
            rows.firstOrNull { it.key == LAST_IMPORT_AT }?.value_?.toLongOrNull()?.let(Instant::fromEpochMilliseconds)
        }

    override suspend fun setLastImportAt(at: Instant) {
        writer.write { put(LAST_IMPORT_AT, at.toEpochMilliseconds().toString()) }
    }

    private fun WriteScope.put(key: String, value: String) {
        if (queries.selectSetting(key).executeAsOneOrNull() == null) {
            queries.insertSetting(SettingRow(key, value, now, now, null, authorId))
            logChange(EntityType.SETTING, key, ChangeType.CREATE)
        } else {
            queries.updateSetting(value, now, key)
            logChange(EntityType.SETTING, key, ChangeType.UPDATE)
        }
    }

    private companion object {
        const val MAIN_CURRENCY = "main_currency"
        const val BUDGET_START_MONTH = "budget_start_month"
        const val LAST_IMPORT_AT = "last_import_at"
    }
}
