package app.moneta.ios

import app.moneta.core.model.common.TodaySource
import app.moneta.ios.demo.DemoFamily
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate
import org.koin.dsl.module

/**
 * [MonetaCore] over the invented family of [DemoFamily], filled on the first opening of [databaseDirectory] and kept there afterwards.
 * [today] is «today» of the whole graph: pass the same one while the same database is used.
 */
@Throws(Exception::class)
suspend fun openDemoCore(databaseDirectory: String, today: LocalDate): MonetaCore {
    val core = MonetaCore(databaseDirectory, "demo", module { single<TodaySource> { TodaySource { flowOf(today) } } })
    core.open()
    if (core.accounts.observeAccounts(includeArchived = true).first().isEmpty()) {
        with(core) {
            DemoFamily(settings, accounts, categories, payees, tags, operations, recurring, allocations, koin.get(), koin.get()).fill(today)
        }
    }
    return core
}
