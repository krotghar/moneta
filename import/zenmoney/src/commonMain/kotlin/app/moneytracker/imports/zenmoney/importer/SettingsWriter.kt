package app.moneytracker.imports.zenmoney.importer

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

internal data class AppliedSettings(
    val mainCurrency: CurrencyCode?,
    val startMonth: YearMonth,
    val warnings: List<ImportWarning>,
)

/** Fills the budget settings only while they are empty; what the user already chose stays. */
internal class SettingsWriter(private val settings: SettingsRepository) {
    suspend fun apply(mappedMainCurrency: CurrencyCode?, today: LocalDate): AppliedSettings {
        val current = settings.observeBudgetSettings().first()
        val warnings = mutableListOf<ImportWarning>()

        var mainCurrency = current.mainCurrency
        if (mainCurrency == null && mappedMainCurrency != null) {
            settings.setMainCurrency(mappedMainCurrency)
            mainCurrency = mappedMainCurrency
        } else if (mainCurrency != null && mappedMainCurrency != null && mainCurrency != mappedMainCurrency) {
            warnings += ImportWarning(ImportWarningKind.MAIN_CURRENCY_DIFFERS)
        }

        var startMonth = current.startMonth
        if (startMonth == null) {
            startMonth = defaultStartMonth(today)
            settings.setBudgetStartMonth(startMonth)
        }
        return AppliedSettings(mainCurrency, startMonth, warnings)
    }

    companion object {
        /**
         * В-1 (current plan, option "a"): the budget starts in the current month, so Zenmoney allocations
         * of the current month count as real ones and only earlier months are reference-only.
         * The only place to change if the answer to В-1 differs.
         */
        fun defaultStartMonth(today: LocalDate): YearMonth = YearMonth(today.year, today.month)
    }
}
