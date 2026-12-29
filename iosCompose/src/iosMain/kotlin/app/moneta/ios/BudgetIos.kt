package app.moneta.ios

import app.moneta.core.designsystem.ios.IOS_KEYPAD_HEIGHT
import app.moneta.feature.budget.ios.IosBudgetNavigator
import app.moneta.feature.budget.ios.IosBudgetPlace
import app.moneta.feature.budget.ios.IosBudgetScreen
import app.moneta.feature.budget.ios.IosBudgetStep
import app.moneta.feature.operations.ios.IosEntryTarget

/** The section «Бюджет» for the native shell. */
class BudgetIos(moneta: MonetaIos) {
    private val koin = moneta.koin

    fun month(navigator: IosBudgetNavigator) = IosBudgetScreen(koin, navigator)

    /** The breakdown of an envelope or a group, by its id. */
    fun details(categoryId: String) = IosBudgetStep(IosBudgetPlace.Details, categoryId)

    /** The form of a payment that waits for «Провести». */
    fun payment(ruleId: String, date: String): IosEntryTarget = IosEntryTarget.Post(ruleId, date)

    companion object {
        /** In points, without the home indicator. */
        const val KEYPAD_HEIGHT: Double = IOS_KEYPAD_HEIGHT
    }
}
