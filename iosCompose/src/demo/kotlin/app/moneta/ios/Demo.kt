package app.moneta.ios

import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.ios.demo.DemoFamily
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.module
import app.moneta.core.model.common.AppCalendar
import kotlin.time.Clock
import kotlin.time.TimeSource

private val today = LocalDate(2026, 12, 29)

/** The day of the comparison for the whole graph: the source of «today» and the clock it is counted from elsewhere. */
internal val demoModules: List<Module> = listOf(
    module {
        single<TodaySource> { TodaySource { flowOf(today) } }
        single<Clock> {
            val noon = today.atTime(12, 0).toInstant(AppCalendar.timeZone)
            val started = TimeSource.Monotonic.markNow()
            object : Clock {
                override fun now() = noon + started.elapsedNow()
            }
        }
    },
)

/** The invented family, on the first start only. */
internal fun fillDemo(koin: Koin) = runBlocking {
    if (koin.get<AccountRepository>().observeAccounts(includeArchived = true).first().isEmpty()) {
        DemoFamily(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get()).fill(today)
    }
    addGoals(koin)
}

/** Two goals on the first savings account: the family itself has none. */
private suspend fun addGoals(koin: Koin) {
    val goals = koin.get<SavingsGoalRepository>()
    if (goals.observeGoals().first().isNotEmpty()) return
    val savings = koin.get<AccountRepository>().observeAccounts(includeArchived = false).first().firstOrNull { !it.inBudget } ?: return
    goals.create(savings.id, SavingsGoalInput("Отпуск", 80_000_000, null))
    goals.create(savings.id, SavingsGoalInput("Подушка", 200_000_000, null))
}
