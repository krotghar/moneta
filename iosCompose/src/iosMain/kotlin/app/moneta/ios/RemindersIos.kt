package app.moneta.ios

import app.moneta.feature.reminders.ios.ReminderPlan
import app.moneta.feature.reminders.ios.ReminderPlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.minutes

/** The daily «Ждут „Провести“»: [onChange] gets every new plan of the notifications, on the main thread. */
class RemindersIos(moneta: MonetaIos, onChange: (ReminderPlan) -> Unit) {
    init {
        if (moneta.failure == null) {
            val koin = moneta.koin
            val plans = ReminderPlanner(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get()).observe().flowOn(Dispatchers.Default)
            moneta.beforeRest { onPlan(plans.first(), onChange) }
            plans
                .retryWhen { _, _ ->
                    delay(1.minutes)
                    true
                }
                .onEach { onChange(it) }
                .launchIn(moneta.scope)
        }
    }

    private suspend fun onPlan(plan: ReminderPlan, onChange: (ReminderPlan) -> Unit) = withContext(Dispatchers.Main) { onChange(plan) }
}
