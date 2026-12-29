package app.moneta.ios

import app.moneta.feature.accounts.ios.IosAccountFormNavigator
import app.moneta.feature.accounts.ios.IosAccountFormScreen
import app.moneta.feature.accounts.ios.IosAccountNavigator
import app.moneta.feature.accounts.ios.IosAccountScreen
import app.moneta.feature.accounts.ios.IosAccountsNavigator
import app.moneta.feature.accounts.ios.IosAccountsScreen
import app.moneta.feature.accounts.ios.IosFormNavigator
import app.moneta.feature.accounts.ios.IosGoalNavigator
import app.moneta.feature.accounts.ios.IosGoalScreen
import app.moneta.feature.accounts.ios.IosScheduleScreen
import app.moneta.feature.accounts.ios.IosSplitScreen
import app.moneta.feature.debts.ios.IosDebtsScreen
import app.moneta.feature.debts.ios.IosPersonNavigator
import app.moneta.feature.debts.ios.IosPersonScreen
import app.moneta.feature.operations.ios.IosEntryTarget

/** The section «Счета» with the debts for the native shell; the ids are UUID strings. */
class AccountsIos(moneta: MonetaIos) {
    private val koin = moneta.koin

    fun accounts(navigator: IosAccountsNavigator) = IosAccountsScreen(koin, navigator)

    fun account(id: String, navigator: IosAccountNavigator) = IosAccountScreen(koin, id, navigator)

    fun schedule(accountId: String) = IosScheduleScreen(koin, accountId)

    /** [accountId] is `null` for a new account. */
    fun accountForm(accountId: String?, navigator: IosAccountFormNavigator) = IosAccountFormScreen(koin, accountId, navigator)

    /** [goalId] is `null` for a new goal. */
    fun goal(accountId: String, goalId: String?, navigator: IosGoalNavigator) = IosGoalScreen(koin, accountId, goalId, navigator)

    /** [source] — the goal the money is taken from, `null` — the money without a goal. */
    fun split(accountId: String, source: String?, takeBack: Boolean, navigator: IosFormNavigator) = IosSplitScreen(koin, accountId, source, takeBack, navigator)

    fun debts(openPerson: (String) -> Unit) = IosDebtsScreen(koin, openPerson)

    fun person(id: String, navigator: IosPersonNavigator) = IosPersonScreen(koin, id, navigator)

    /** A new operation like this one, for the entry sheet. */
    fun repeatOf(operationId: String): IosEntryTarget = IosEntryTarget.Repeat(operationId)

    /** «Провести» with the entry sheet; [date] is ISO. */
    fun posting(ruleId: String, date: String): IosEntryTarget = IosEntryTarget.Post(ruleId, date)
}
