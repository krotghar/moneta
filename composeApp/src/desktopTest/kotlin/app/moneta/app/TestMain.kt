package app.moneta.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

private const val SETTLE_MILLIS = 10_000L

/**
 * `Main` of a test whose view models count on `Dispatchers.Default`: a cancelled count ends there later than the test and
 * comes back to `Main`, by then of the next test.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class TestMain(private val scheduler: TestCoroutineScheduler) {
    // Unconfined: the lifecycle asks `Main` for its thread and waits for the answer.
    private val main = Seen(UnconfinedTestDispatcher(scheduler))

    init {
        failOnUncaught()
        Dispatchers.setMain(main)
    }

    /** To be called when the scene is closed and the view models are cleared; [close] frees what they read. */
    fun reset(close: () -> Unit) {
        try {
            try {
                settle()
            } finally {
                failOnUncaught()
            }
        } finally {
            try {
                close()
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private fun settle() {
        val deadline = System.nanoTime() + SETTLE_MILLIS * 1_000_000
        while (true) {
            scheduler.runCurrent()
            val left = main.jobs.filter { it.isCancelled && !it.isCompleted }
            if (left.isEmpty()) return
            check(System.nanoTime() < deadline) { "Cancelled but not over: $left" }
            Thread.sleep(1)
        }
    }

    /** `runTest` throws what coroutines have thrown before it, and from the first one on such errors are kept for it. */
    private fun failOnUncaught() = runTest { }
}

/** [main] that remembers the coroutines which have come to it and those above them: one may come only at its very end. */
@OptIn(InternalCoroutinesApi::class, ExperimentalCoroutinesApi::class)
private class Seen(private val main: TestDispatcher) : CoroutineDispatcher(), Delay by main {
    val jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    override fun isDispatchNeeded(context: CoroutineContext): Boolean {
        generateSequence(context[Job]) { it.parent }.forEach(jobs::add)
        return main.isDispatchNeeded(context)
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) = main.dispatch(context, block)
}
