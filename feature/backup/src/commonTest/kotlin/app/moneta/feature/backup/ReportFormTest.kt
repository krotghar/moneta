package app.moneta.feature.backup

import app.moneta.core.model.common.ProblemReports
import app.moneta.feature.backup.settings.FormTab
import app.moneta.feature.backup.settings.ReportForm
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FORM_URL = "https://issue.example.invalid/#t=rl_test"

@OptIn(ExperimentalCoroutinesApi::class)
class ReportFormTest {
    private val log = mutableListOf<String>()
    private val answer = CompletableDeferred<String?>()
    private val reports = object : ProblemReports by ProblemReports.None {
        override suspend fun formUrl(): String? {
            log += "asked"
            return answer.await()
        }
    }
    private val tab = object : FormTab.Taken {
        override fun show(url: String) {
            log += "shown $url"
        }

        override fun close() {
            log += "closed"
        }
    }

    private fun ReportForm.open(scope: CoroutineScope) =
        open(scope, onAddress = { log += "address $it" }, onBlocked = { log += "blocked" })

    @Test
    fun `WHEN the platform needs a tab EXPECT it taken at the click and given the address later`() = runTest {
        // Prepare
        val form = ReportForm(reports) { tab.also { log += "taken" } }
        val expected = listOf("taken", "asked", "answer", "shown $FORM_URL")

        // Do
        form.open(this)
        log += "answer"
        answer.complete(FORM_URL)
        advanceUntilIdle()

        // Check
        assertEquals(expected, log)
    }

    @Test
    fun `WHEN the browser blocks the tab EXPECT a message and no link asked`() = runTest {
        // Prepare
        val form = ReportForm(reports) { FormTab.Blocked }
        val expected = listOf("blocked") to false

        // Do
        form.open(this)
        advanceUntilIdle()
        val actual = log to form.busy.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there turns out to be no form EXPECT the taken tab closed`() = runTest {
        // Prepare
        val form = ReportForm(reports) { tab }
        val expected = listOf("asked", "closed")

        // Do
        form.open(this)
        answer.complete(null)
        advanceUntilIdle()

        // Check
        assertEquals(expected, log)
    }

    @Test
    fun `WHEN the screen goes away before the answer EXPECT the taken tab closed and the form free`() = runTest {
        // Prepare
        val form = ReportForm(reports) { tab }
        val screen = CoroutineScope(StandardTestDispatcher(testScheduler))
        val expected = listOf("asked", "closed") to false

        // Do
        form.open(screen)
        screen.cancel()
        advanceUntilIdle()
        val actual = log to form.busy.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN clicked again before the answer EXPECT one tab`() = runTest {
        // Prepare
        val form = ReportForm(reports) { tab.also { log += "taken" } }
        val expected = listOf("taken", "asked", "shown $FORM_URL")

        // Do
        form.open(this)
        form.open(this)
        answer.complete(FORM_URL)
        advanceUntilIdle()

        // Check
        assertEquals(expected, log)
    }

    @Test
    fun `WHEN the platform needs no tab EXPECT the address handed over`() = runTest {
        // Prepare
        val form = ReportForm(reports) { FormTab.NotNeeded }
        val expected = listOf("asked", "address $FORM_URL")

        // Do
        form.open(this)
        answer.complete(FORM_URL)
        advanceUntilIdle()

        // Check
        assertEquals(expected, log)
    }
}
