package app.moneta.ios

import app.moneta.core.designsystem.ios.IosPlanned
import app.moneta.feature.operations.ios.IosCategoryPickScreen
import app.moneta.feature.operations.ios.IosDebtKind
import app.moneta.feature.operations.ios.IosEntryKind
import app.moneta.feature.operations.ios.IosEntryNavigator
import app.moneta.feature.operations.ios.IosEntryScreen
import app.moneta.feature.operations.ios.IosEntryTarget
import app.moneta.feature.operations.ios.IosFeedNavigator
import app.moneta.feature.operations.ios.IosFeedScreen
import app.moneta.feature.operations.ios.IosPlannedActions
import app.moneta.feature.operations.ios.IosRecurringScreen
import app.moneta.feature.operations.ios.IosRuleNavigator
import app.moneta.feature.operations.ios.IosRuleScreen
import app.moneta.feature.operations.ios.IosRuleTarget
import app.moneta.feature.operations.ios.IosRuleUnit
import app.moneta.feature.operations.ios.IosUncategorizedNavigator
import app.moneta.feature.operations.ios.IosUncategorizedScreen

/** The section «Операции» for the native shell. */
class OperationsIos(moneta: MonetaIos) {
    private val koin = moneta.koin

    fun feed(navigator: IosFeedNavigator) = IosFeedScreen(koin, navigator)

    fun uncategorized(navigator: IosUncategorizedNavigator) = IosUncategorizedScreen(koin, navigator)

    /** The list of the categories for a written operation. */
    fun category(operationId: String, onPicked: () -> Unit) = IosCategoryPickScreen(koin, operationId, onPicked)

    /** «Провести» of a planned payment; [onForm] — it needs the form. */
    fun post(planned: IosPlanned, onForm: (IosEntryTarget) -> Unit) = IosPlannedActions(koin).post(planned, onForm)

    fun skip(planned: IosPlanned) = IosPlannedActions(koin).skip(planned)

    /** The form of a planned payment. */
    fun planned(planned: IosPlanned): IosEntryTarget = IosEntryTarget.Post(planned.ruleId, planned.date, planned = planned.repeats == null)

    fun entry(target: IosEntryTarget, navigator: IosEntryNavigator) = IosEntryScreen(koin, target, navigator)

    fun recurring(open: (IosRuleTarget) -> Unit) = IosRecurringScreen(koin, open)

    fun rule(target: IosRuleTarget, navigator: IosRuleNavigator) = IosRuleScreen(koin, target, navigator)

    /** The ids are UUID strings; [loanAccountId] — the payment of this loan. */
    fun newRule(loanAccountId: String?): IosRuleTarget = IosRuleTarget.New(loanAccountId)

    fun ruleFrom(operationId: String, unit: IosRuleUnit, step: Int): IosRuleTarget = IosRuleTarget.FromOperation(operationId, unit, step)

    fun editRule(id: String): IosRuleTarget = IosRuleTarget.Edit(id)

    /** The target of a new operation; the ids are UUID strings. */
    fun newOperation(kind: IosEntryKind?, accountId: String?, toAccountId: String?, categoryId: String?): IosEntryTarget =
        IosEntryTarget.New(kind, accountId, toAccountId, categoryId)

    /** The target of a new debt; [personId] is a UUID string. */
    fun newDebt(personId: String?, kind: IosDebtKind?): IosEntryTarget = IosEntryTarget.Debt(personId, kind)

    fun editOperation(id: String): IosEntryTarget = IosEntryTarget.Edit(id)
}
