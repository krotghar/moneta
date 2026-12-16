package app.moneta.feature.analytics.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCategoryRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import kotlin.test.Test
import kotlin.test.assertEquals

private val pace = AnalyticsPaceRoute()
private val categories = AnalyticsCategoriesRoute
private val cafe = AnalyticsCategoryRoute("cafe")

class ReportPaneModelTest {
    @Test
    fun `WHEN a report is opened from the column EXPECT it on top of the stack`() {
        // Prepare
        val model = ReportPaneModel(categories)
        val expected = listOf(categories, cafe)

        // Do
        model.push(cafe)

        // Check
        val actual = model.stack.map { it.route }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the top report is opened again EXPECT no second level`() {
        // Prepare
        val model = ReportPaneModel(categories)
        model.push(cafe)
        val expected = listOf(categories, cafe)

        // Do
        model.push(cafe)

        // Check
        val actual = model.stack.map { it.route }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN back is pressed on the first report EXPECT it stays`() {
        // Prepare
        val model = ReportPaneModel(pace)
        val expected = listOf(pace)

        // Do
        model.pop()

        // Check
        val actual = model.stack.map { it.route }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another report is chosen in the summary EXPECT it alone in the column`() {
        // Prepare
        val model = ReportPaneModel(categories)
        model.push(cafe)
        val expected = listOf(AnalyticsTrendsRoute)

        // Do
        model.show(AnalyticsTrendsRoute)

        // Check
        val actual = model.stack.map { it.route }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the open report is chosen in the summary again EXPECT its first level kept and the deeper ones dropped`() {
        // Prepare
        val model = ReportPaneModel(categories)
        val first = model.stack.first()
        model.push(cafe)
        val expected = listOf(first)

        // Do
        model.show(categories)

        // Check
        val actual = model.stack.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a level has left the stack EXPECT its view models cleared`() {
        // Prepare
        val model = ReportPaneModel(categories)
        model.push(cafe)
        val gone = model.stack.last()
        ViewModelProvider.create(gone.viewModelStore, viewModelFactory { initializer { ReportPaneModel(pace) } })[ReportPaneModel::class]
        model.pop()
        val expected = emptySet<String>()

        // Do
        model.releaseGone()

        // Check
        val actual = gone.viewModelStore.keys()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN levels are released EXPECT the ids of the gone ones only`() {
        // Prepare
        val model = ReportPaneModel(categories)
        model.push(cafe)
        val expected = listOf(model.stack.last().id)
        model.pop()

        // Do
        val actual = model.releaseGone()

        // Check
        assertEquals(expected, actual)
    }
}
