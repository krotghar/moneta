package app.moneytracker.feature.imports.ui.model

import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.imports.zenmoney.model.ImportStage
import kotlin.test.Test
import kotlin.test.assertEquals

private val allStages = ImportStage.entries

private fun ProgressModel.statuses(): List<StepStatus> = steps.map { it.status }
private fun ProgressModel.countOf(title: String): String? = steps.first { it.title == title }.count

class ProgressModelTest {

    @Test
    fun `WHEN loading EXPECT first step active and others waiting`() {
        // Prepare
        val expected = listOf(StepStatus.ACTIVE) + List(8) { StepStatus.WAITING }

        // Do
        val actual = progressModel(ImportUiState.Loading).statuses()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loading EXPECT rules notice shown`() {
        // Prepare
        val expected = true

        // Do
        val actual = progressModel(ImportUiState.Loading).showRulesNotice

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts stage is complete EXPECT categories step active`() {
        // Prepare
        val state = ImportUiState.Importing(ImportStage.ACCOUNTS, done = 3, total = 3)
        val expected = List(2) { StepStatus.DONE } + StepStatus.ACTIVE + List(6) { StepStatus.WAITING }

        // Do
        val actual = progressModel(state).statuses()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import just started EXPECT accounts step active`() {
        // Prepare
        val state = ImportUiState.Importing(ImportStage.SETTINGS, done = 0, total = 0)
        val expected = listOf(StepStatus.DONE, StepStatus.ACTIVE) + List(7) { StepStatus.WAITING }

        // Do
        val actual = progressModel(state).statuses()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are half done EXPECT fraction counter and percent`() {
        // Prepare
        val state = ImportUiState.Importing(ImportStage.OPERATIONS, done = 8_420, total = 14_930)
        val model = progressModel(state)
        val expected = Triple(8_420f / 14_930f, "8\u2009\u2060420 из 14\u2009\u2060930", 56)

        // Do
        val actual = Triple(model.fraction, model.counter, model.percent)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are half done EXPECT operations step active`() {
        // Prepare
        val state = ImportUiState.Importing(ImportStage.OPERATIONS, done = 8_420, total = 14_930)
        val expected = List(5) { StepStatus.DONE } + StepStatus.ACTIVE + List(3) { StepStatus.WAITING }

        // Do
        val actual = progressModel(state).statuses()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are complete EXPECT budgets step active and no fraction`() {
        // Prepare
        val state = ImportUiState.Importing(ImportStage.OPERATIONS, done = 14_930, total = 14_930)
        val model = progressModel(state)
        val expected = Pair(StepStatus.ACTIVE, null)

        // Do
        val actual = Pair(model.steps[6].status, model.fraction)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance check is complete EXPECT every step done`() {
        // Prepare
        val state = ImportUiState.Importing(ImportStage.BALANCE_CHECK, done = 1, total = 1)
        val expected = List(9) { StepStatus.DONE }

        // Do
        val actual = progressModel(state).statuses()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stages are finished EXPECT counts from finished with categories plus labels`() {
        // Prepare
        val finished = mapOf(
            ImportStage.SETTINGS to 1,
            ImportStage.ACCOUNTS to 8,
            ImportStage.CATEGORIES to 38,
            ImportStage.LABELS to 12,
            ImportStage.PAYEES to 1_312,
        )
        val state = ImportUiState.Importing(ImportStage.PAYEES, done = 1_312, total = 1_312, finished = finished)
        val expected = listOf("8", "50", "1\u2009\u2060312")

        // Do
        val model = progressModel(state)
        val actual = listOf(model.countOf("Счета"), model.countOf("Категории и метки"), model.countOf("Получатели"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are running EXPECT done over total in the step count`() {
        // Prepare
        val state = ImportUiState.Importing(ImportStage.OPERATIONS, done = 8_420, total = 14_930)
        val expected = "8\u2009\u2060420 / 14\u2009\u2060930"

        // Do
        val actual = progressModel(state).countOf("Операции")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are finished EXPECT total in the step count`() {
        // Prepare
        val state = ImportUiState.Importing(
            ImportStage.ALLOCATIONS, done = 0, total = 5,
            finished = mapOf(ImportStage.OPERATIONS to 14_930),
        )
        val expected = "14\u2009\u2060930"

        // Do
        val actual = progressModel(state).countOf("Операции")

        // Check
        assertEquals(expected, actual)
    }
}
