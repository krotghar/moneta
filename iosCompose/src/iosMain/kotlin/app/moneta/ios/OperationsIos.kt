package app.moneta.ios

import app.moneta.feature.operations.ios.IosEntryKind
import app.moneta.feature.operations.ios.IosEntryNavigator
import app.moneta.feature.operations.ios.IosEntryScreen
import app.moneta.feature.operations.ios.IosEntryTarget
import app.moneta.feature.operations.ios.IosFeedNavigator
import app.moneta.feature.operations.ios.IosFeedScreen
import app.moneta.feature.operations.ios.IosUncategorizedScreen

/** The section «Операции» for the native shell. */
class OperationsIos(moneta: MonetaIos) {
    private val koin = moneta.koin

    fun feed(navigator: IosFeedNavigator) = IosFeedScreen(koin, navigator)

    fun uncategorized(open: (IosEntryTarget) -> Unit) = IosUncategorizedScreen(koin, open)

    fun entry(target: IosEntryTarget, navigator: IosEntryNavigator) = IosEntryScreen(koin, target, navigator)

    /** The target of a new operation; the ids are UUID strings. */
    fun newOperation(kind: IosEntryKind?, accountId: String?, toAccountId: String?, categoryId: String?): IosEntryTarget =
        IosEntryTarget.New(kind, accountId, toAccountId, categoryId)

    fun editOperation(id: String): IosEntryTarget = IosEntryTarget.Edit(id)
}
