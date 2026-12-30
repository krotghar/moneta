package app.moneta.ios

import app.moneta.core.designsystem.ios.IOS_CALC_KEYPAD_HEIGHT
import app.moneta.core.designsystem.ios.IosPageHost
import app.moneta.feature.backup.ios.IosBackupNavigator
import app.moneta.feature.backup.ios.IosBackupScreen
import app.moneta.feature.backup.ios.IosMoreNavigator
import app.moneta.feature.backup.ios.IosMoreScreen
import app.moneta.feature.categories.ios.IosCategoriesNavigator
import app.moneta.feature.categories.ios.IosCategoriesScreen
import app.moneta.feature.categories.ios.IosCategoryPage
import app.moneta.feature.categories.ios.IosMergePage
import app.moneta.feature.categories.ios.IosPayeePage
import app.moneta.feature.categories.ios.IosPayeesNavigator
import app.moneta.feature.categories.ios.IosPayeesScreen
import app.moneta.feature.categories.ios.IosTagPage
import app.moneta.feature.currency.ios.IosCalculatorScreen
import app.moneta.feature.currency.ios.IosRatePage
import app.moneta.feature.currency.ios.IosRateScreen
import app.moneta.feature.currency.ios.IosRatesScreen

/** The section «Ещё» for the native shell; the ids are UUID strings, a currency is its code. */
class MoreIos(moneta: MonetaIos) {
    private val koin = moneta.koin

    fun sections(version: String, navigator: IosMoreNavigator) = IosMoreScreen(koin, version, navigator)

    fun categories(navigator: IosCategoriesNavigator) = IosCategoriesScreen(koin, navigator)

    /** [id] is `null` for a new category, then [parentId] is its group. */
    fun category(id: String?, parentId: String?, income: Boolean, host: IosPageHost) = IosCategoryPage(koin, id, parentId, income, host)

    /** From the budget: [onSaved] — it is written, not just closed. */
    fun addCategory(host: IosPageHost, onSaved: (id: String) -> Unit) = IosCategoryPage(koin, null, null, income = false, host, onSaved)

    fun tag(id: String?, host: IosPageHost) = IosTagPage(koin, id, host)

    fun payees(navigator: IosPayeesNavigator) = IosPayeesScreen(koin, navigator)

    fun payee(id: String, host: IosPageHost, onMerge: () -> Unit) = IosPayeePage(koin, id, host, onMerge)

    fun merge(id: String, host: IosPageHost) = IosMergePage(koin, id, host)

    fun rates(openRate: (String) -> Unit) = IosRatesScreen(koin, openRate)

    fun rate(currency: String, openForm: (String?) -> Unit) = IosRateScreen(koin, currency, openForm)

    fun rateForm(currency: String, day: String?, host: IosPageHost) = IosRatePage(koin, currency, day, host)

    fun calculator() = IosCalculatorScreen(koin)

    fun backup(navigator: IosBackupNavigator) = IosBackupScreen(koin, navigator)

    companion object {
        /** In points, without the home indicator. */
        const val KEYPAD_HEIGHT: Double = IOS_CALC_KEYPAD_HEIGHT
    }
}
