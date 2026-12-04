package app.moneta.feature.operations.feed

import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.SyncNowResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.plus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private fun button(kind: SyncButtonKind) = SyncButtonState(kind, "icon-$kind", null, "tip-$kind", "desc-$kind")

private class FakeSyncControl(initial: SyncButtonState?) : SyncControl {
    val state = MutableStateFlow(initial)
    var result: CompletableDeferred<SyncNowResult> = CompletableDeferred(SyncNowResult.Synced(0))
    var calls = 0

    override fun observeButton(): Flow<SyncButtonState?> = state

    override suspend fun syncNow(): SyncNowResult {
        calls++
        return result.await()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SyncButtonViewModelTest {

    @BeforeTest
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /** Subscribes to state (it is `WhileSubscribed`) and collects events. */
    private fun TestScope.open(control: FakeSyncControl): Pair<SyncButtonViewModel, MutableList<SyncButtonEvent>> {
        val viewModel = SyncButtonViewModel(control)
        val events = mutableListOf<SyncButtonEvent>()
        val unconfined = UnconfinedTestDispatcher(testScheduler)
        viewModel.state.launchIn(backgroundScope + unconfined)
        viewModel.events.onEach(events::add).launchIn(backgroundScope + unconfined)
        return viewModel to events
    }

    @Test
    fun `WHEN tap in done and three records received EXPECT received event and one sync`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Done)).apply { result = CompletableDeferred(SyncNowResult.Synced(3)) }
        val (viewModel, events) = open(control)
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()

        // Check
        val expected = listOf<Any>(listOf(SyncButtonEvent.Received(3)), 1)
        val actual = listOf(events.toList(), control.calls)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tap in done and nothing received EXPECT no events`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Done)).apply { result = CompletableDeferred(SyncNowResult.Synced(0)) }
        val (viewModel, events) = open(control)
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()

        // Check
        val expected = emptyList<SyncButtonEvent>()
        val actual = events.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tap in error and sync fails EXPECT failed event`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Error)).apply { result = CompletableDeferred(SyncNowResult.Failed("failure-text")) }
        val (viewModel, events) = open(control)
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()

        // Check
        val expected = listOf(SyncButtonEvent.Failed("failure-text"))
        val actual = events.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tap in done and sync fails EXPECT no events`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Done)).apply { result = CompletableDeferred(SyncNowResult.Failed("failure-text")) }
        val (viewModel, events) = open(control)
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()

        // Check
        val expected = emptyList<SyncButtonEvent>()
        val actual = events.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tap in attention EXPECT open sync event and no sync`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Attention))
        val (viewModel, events) = open(control)
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()

        // Check
        val expected = listOf<Any>(listOf(SyncButtonEvent.OpenSync), 0)
        val actual = listOf(events.toList(), control.calls)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tap in running EXPECT nothing happens`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Running))
        val (viewModel, events) = open(control)
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()

        // Check
        val expected = listOf<Any>(emptyList<SyncButtonEvent>(), 0)
        val actual = listOf(events.toList(), control.calls)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two taps before the answer EXPECT one sync`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Done)).apply { result = CompletableDeferred() }
        val (viewModel, _) = open(control)
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()
        viewModel.onTap()
        advanceUntilIdle()
        control.result.complete(SyncNowResult.Synced(0))
        advanceUntilIdle()

        // Check
        val expected = 1
        val actual = control.calls
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tap after the previous sync answered EXPECT second sync`() = runTest {
        // Prepare
        val control = FakeSyncControl(button(SyncButtonKind.Done))
        val (viewModel, _) = open(control)
        advanceUntilIdle()
        viewModel.onTap()
        advanceUntilIdle()

        // Do
        viewModel.onTap()
        advanceUntilIdle()

        // Check
        val expected = 2
        val actual = control.calls
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN received count is 1 3 5 21 EXPECT plural forms`() {
        // Prepare
        val expected = listOf(
            "Получено 1 изменение от семьи",
            "Получено 3 изменения от семьи",
            "Получено 5 изменений от семьи",
            "Получено 21 изменение от семьи",
        )

        // Do
        val actual = listOf(1, 3, 5, 21).map(::receivedText)

        // Check
        assertEquals(expected, actual)
    }
}
