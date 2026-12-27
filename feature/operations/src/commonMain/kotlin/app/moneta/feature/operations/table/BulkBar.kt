package app.moneta.feature.operations.table

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.table.logic.TableRow
import org.koin.compose.koinInject

private val BarShape = RoundedCornerShape(14.dp)
private val ButtonShape = RoundedCornerShape(9.dp)
private val BarHeight = 46.dp

/** What is left out as the bar gets narrower: the sums, then the key of the category, then the words of two buttons. */
private const val NO_SUMS = 1
private const val NO_KEY = 2
private const val ICONS = 3

private const val CLOSE_FORM = "Сначала закройте форму"

/** The strip under the table with the bar of the marked rows: over the list it would cover the last rows for good. */
@Composable
internal fun BulkStrip(host: TableHost, content: TableUiState.Content) {
    val rows by remember(host, content) {
        derivedStateOf {
            val marked = host.table.marked
            if (marked.isEmpty()) emptyList() else content.rows.filter { it.key in marked }
        }
    }
    if (rows.isEmpty()) return
    val requests = koinInject<FeedRequests>()
    DisposableEffect(requests) {
        requests.showBar(true)
        onDispose { requests.showBar(false) }
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 9.dp).heightIn(min = BarHeight), contentAlignment = Alignment.Center) {
        BulkBar(host, content, rows)
    }
}

@Composable
private fun BulkBar(host: TableHost, content: TableUiState.Content, rows: List<TableRow>) {
    val colors = MonetaTheme.colors
    val summary by host.model.selection.collectAsState()
    val planned = rows.all { it.occurrence != null }
    val fits = remember(content.base, rows) {
        BulkField.entries.associateWith { BulkEstimate.of(content.base, rows, it).fitting.isNotEmpty() }
    }
    val locked = host.formOpen
    val deletable = !locked && rows.any { it.operation != null }
    fun enabled(field: BulkField) = !locked && fits.getValue(field)
    val touch = LocalTouchInput.current

    SubcomposeLayout { constraints ->
        var level = 0
        fun content(level: Int) = subcompose(level) {
            Row(
                Modifier
                    .height(BarHeight)
                    .clip(BarShape)
                    .background(colors.inverseSurface)
                    .padding(start = 16.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Title(rows.size, if (locked) CLOSE_FORM else summary?.total?.takeIf { level < NO_SUMS })
                if (planned) {
                    BarButton("check", "Провести", enabled = !locked, onClick = host::postSelected)
                } else {
                    BarButton(
                        "category", "Категория", enabled = enabled(BulkField.Category),
                        key = "C".takeIf { level < NO_KEY && !touch },
                        modifier = Modifier.menuAnchor { host.barAnchors[BulkField.Category] = it },
                    ) { host.openBulk(BulkField.Category) }
                    BarButton(
                        "credit_card", "Счёт", enabled = enabled(BulkField.Account),
                        modifier = Modifier.menuAnchor { host.barAnchors[BulkField.Account] = it },
                    ) { host.openBulk(BulkField.Account) }
                    BarButton(
                        "sell", "Метка", words = level < ICONS, enabled = enabled(BulkField.Tags),
                        modifier = Modifier.menuAnchor { host.barAnchors[BulkField.Tags] = it },
                    ) { host.openBulk(BulkField.Tags) }
                    BarButton(
                        "event", "Дата", words = level < ICONS, enabled = enabled(BulkField.Date),
                        modifier = Modifier.menuAnchor { host.barAnchors[BulkField.Date] = it },
                    ) { host.openBulk(BulkField.Date) }
                }
                BarButton("delete", "Удалить", enabled = deletable, onClick = host::deleteSelected)
                BarButton("close", "Снять выделение", words = false) {
                    host.table.clearMarks()
                    host.table.focus()
                }
            }
        }.single()
        var measured = content(level)
        while (level < ICONS && measured.maxIntrinsicWidth(constraints.maxHeight) > constraints.maxWidth) measured = content(++level)
        val placed = measured.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(placed.width, placed.height) { placed.place(0, 0) }
    }
}

/** «Выбрано 11 · −80 500 ֏». */
@Composable
private fun Title(count: Int, total: String?) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Выбрано $count") }
        if (total != null) {
            append(" · ")
            append(withCurrencyGlyphs(total))
        }
    }
    Text(
        text,
        Modifier.padding(end = 10.dp),
        style = MonetaTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
        color = MonetaTheme.colors.inverseOnSurface,
        maxLines = 1,
    )
}

/** Without [words] the icon alone, named for a screen reader. */
@Composable
private fun BarButton(
    icon: String,
    text: String,
    modifier: Modifier = Modifier,
    words: Boolean = true,
    enabled: Boolean = true,
    key: String? = null,
    onClick: () -> Unit,
) {
    val base = MonetaTheme.colors.inverseOnSurface
    val color = if (enabled) base else base.copy(alpha = 0.38f)
    val height = denseHeight(32.dp)
    Row(
        modifier
            .then(if (words) Modifier.height(height) else Modifier.size(height).widthIn(min = height))
            .clip(ButtonShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (words) Modifier.padding(horizontal = 10.dp) else Modifier.semantics { contentDescription = text }),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 18.dp, tint = color)
        if (words) Text(text, style = MonetaTheme.typography.labelLarge.copy(fontSize = 13.sp), color = color, maxLines = 1)
        if (key != null) Key(key, color)
    }
}

@Composable
private fun Key(name: String, color: Color) {
    Text(
        name,
        Modifier.clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 5.dp),
        style = MonetaTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
        color = color,
    )
}
