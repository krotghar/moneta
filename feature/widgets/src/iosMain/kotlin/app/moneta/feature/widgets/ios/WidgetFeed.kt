package app.moneta.feature.widgets.ios

import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.feature.widgets.accountLinesOf
import app.moneta.feature.widgets.retryDelayMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.Json

/** Keeps [file] equal to what the app shows; [onChange] is called after every real change of it, on any thread. */
class WidgetFeed(
    private val budget: BudgetService,
    private val today: TodaySource,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val file: WidgetFile,
    private val onChange: () -> Unit,
) {
    private val writing = Mutex()
    private var written: String? = null
    private var writtenDay = Long.MIN_VALUE

    /** Writes after every edit, synchronization and turn of the day, never ends. */
    @OptIn(FlowPreview::class)
    suspend fun follow() {
        observe().debounce(SETTLE_MILLIS)
            .retryWhen { _, attempt ->
                delay(retryDelayMillis(attempt))
                true
            }
            .collect { write(it) }
    }

    /** Writes the state of this moment: the app is about to be suspended, [follow] may not be in time. */
    suspend fun writeNow() {
        val day = today.observeToday().first()
        write(snapshot(day, budget::latestMonth))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observe(): Flow<WidgetSnapshot> = today.observeToday().flatMapLatest { day ->
        combine(
            budget.observeMonth(day.yearMonth),
            budget.observeMonth(day.plus(1, DateTimeUnit.MONTH).yearMonth),
            categories.observeCategories(includeArchived = false),
            accounts.observeAccounts(includeArchived = false),
            accounts.observeBalances(asOf = day),
        ) { current, next, categories, accounts, balances -> widgetSnapshotOf(day, current, next, categories, accountLinesOf(accounts, balances), outsideLinesOf(accounts, balances)) }
    }.flowOn(Dispatchers.Default)

    private suspend fun snapshot(day: LocalDate, month: suspend (YearMonth) -> BudgetSnapshot): WidgetSnapshot = withContext(Dispatchers.Default) {
        val live = accounts.observeAccounts(includeArchived = false).first()
        val balances = accounts.observeBalances(asOf = day).first()
        widgetSnapshotOf(
            today = day,
            current = month(day.yearMonth),
            next = month(day.plus(1, DateTimeUnit.MONTH).yearMonth),
            categories = categories.observeCategories(includeArchived = false).first(),
            accounts = accountLinesOf(live, balances),
            outside = outsideLinesOf(live, balances),
        )
    }

    private suspend fun write(snapshot: WidgetSnapshot) = writing.withLock {
        // [follow] may still count by yesterday after a sleep, when [writeNow] has already written today.
        val day = snapshot.days.first().from
        if (day < writtenDay) return@withLock
        val text = json.encodeToString(WidgetSnapshot.serializer(), snapshot)
        if (text == written) return@withLock
        if (withContext(Dispatchers.Default) { file.write(text) }) {
            written = text
            writtenDay = day
            onChange()
        }
    }

    private companion object {
        const val SETTLE_MILLIS = 500L
        val json = Json { explicitNulls = false; encodeDefaults = true }
    }
}
