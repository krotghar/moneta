package app.moneta.app.palette

import app.moneta.app.more.MoreTab
import app.moneta.core.model.account.AccountId
import app.moneta.core.navigation.Route

/** The moves of the quick jump; each asks about unsaved text first. */
internal class ShellActions(
    val section: (Int) -> Unit,
    val newOperation: () -> Unit,
    val account: (AccountId) -> Unit,
    val open: (section: Int, route: Route) -> Unit,
    val more: (MoreTab) -> Unit,
    val report: () -> Unit,
)
