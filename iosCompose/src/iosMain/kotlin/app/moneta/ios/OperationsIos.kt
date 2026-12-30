package app.moneta.ios

import app.moneta.core.designsystem.ios.IOS_COMPACT_KEYPAD_HEIGHT
import app.moneta.core.designsystem.ios.IOS_COMPACT_KEYPAD_UNDER
import app.moneta.core.designsystem.ios.IosPlanned
import app.moneta.feature.operations.ios.IosCategoryPickScreen
import app.moneta.feature.operations.ios.IosEntryKind
import app.moneta.feature.operations.ios.IosEntryNavigator
import app.moneta.feature.operations.ios.IosEntryScreen
import app.moneta.feature.operations.ios.IosEntryTarget
import app.moneta.feature.operations.ios.IosFeedNavigator
import app.moneta.feature.operations.ios.IosFeedScreen
import app.moneta.feature.operations.ios.IosOperationActions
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

    companion object {
        /** Probe, in points. */
        const val COMPACT_KEYPAD_HEIGHT: Double = IOS_COMPACT_KEYPAD_HEIGHT
        const val COMPACT_KEYPAD_UNDER: Double = IOS_COMPACT_KEYPAD_UNDER
    }

    fun feed(navigator: IosFeedNavigator) = IosFeedScreen(koin, navigator)

    fun uncategorized(navigator: IosUncategorizedNavigator) = IosUncategorizedScreen(koin, navigator)

    /** The list of the categories for a written operation. */
    fun category(operationId: String, onPicked: () -> Unit) = IosCategoryPickScreen(koin, operationId, onPicked)

    /** Of the rows of any section. */
    val actions: IosOperationActions by lazy { IosOperationActions(koin) }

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
    fun newOperation(kind: IosEntryKind?, accountId: String?, toAccountId: String?, categoryId: String?, goalId: String?): IosEntryTarget =
        IosEntryTarget.New(kind, accountId, toAccountId, categoryId, goalId)

    /** The same purchase again, dated today. */
    fun repeatOf(id: String): IosEntryTarget = IosEntryTarget.Repeat(id)

    /** The target of a new debt; [personId] is a UUID string, [kind] — `GIVE`, `TAKE` or `RETURN`. */
    fun newDebt(personId: String?, kind: String?): IosEntryTarget = IosEntryTarget.Debt(personId, kind)

    fun editOperation(id: String): IosEntryTarget = IosEntryTarget.Edit(id)
}
