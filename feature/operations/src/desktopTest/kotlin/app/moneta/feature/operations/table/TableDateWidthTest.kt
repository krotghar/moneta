package app.moneta.feature.operations.table

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.operations.table.line.LineDate
import app.moneta.feature.operations.table.logic.TableRowMapper
import app.moneta.feature.operations.table.logic.expense
import app.moneta.feature.operations.table.logic.refsWith
import app.moneta.testing.SwingThreadRule
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class TableDateWidthTest {
    @get:Rule
    val swing = SwingThreadRule()

    @Test
    fun `WHEN dates of this year and of others are written EXPECT all of them to fit the column on every window`() {
        // Prepare
        lateinit var measurer: TextMeasurer
        lateinit var style: TextStyle
        val scene = ImageComposeScene(100, 100, Density(1f)) {
            MonetaTheme {
                measurer = rememberTextMeasurer(0)
                style = MonetaTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.5.sp)
            }
        }
        scene.render(0)
        val refs = refsWith()
        val days = listOf(2025, 2026, 2027).flatMap { year -> List(365) { LocalDate(year, 1, 1).plus(it, DateTimeUnit.DAY) } }
        val rows = TableRowMapper.map(days.map { expense.copy(date = it) }, refs, emptySet()).rows
        val expected = emptyList<String>()

        // Do
        val actual = listOf(840, 1024, 1200, 1400, 1800).flatMap { width ->
            val widths = TableWidths.of(WindowLayout(width.dp, 900.dp))
            rows.map { it.dateText(widths.weekday) }
                .distinct()
                .filter { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width > widths.date.value }
                .map { "$width: $it" } +
                // The closed date field of the entry line is as wide inside as the column.
                days.map { LineDate.text(it, refs.today) }
                    .distinct()
                    .filter { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width > widths.date.value }
                    .map { "$width, line: $it" }
        }
        scene.close()

        // Check
        assertEquals(expected, actual)
    }
}
