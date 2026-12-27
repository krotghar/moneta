package app.moneta.core.designsystem.table

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.theme.MonetaTheme

internal actual val platformIsApple: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac")

internal actual val platformHasScrollbar: Boolean = true

@Composable
internal actual fun TableScrollbar(list: LazyListState, modifier: Modifier) {
    val colors = MonetaTheme.colors
    VerticalScrollbar(
        adapter = rememberScrollbarAdapter(list),
        modifier = modifier.fillMaxHeight().padding(vertical = 2.dp),
        style = ScrollbarStyle(
            minimalHeight = 36.dp,
            thickness = TableMetrics.Scrollbar,
            shape = RoundedCornerShape(TableMetrics.Scrollbar / 2),
            hoverDurationMillis = 150,
            unhoverColor = colors.outlineVariant.copy(alpha = 0.7f),
            hoverColor = colors.outline,
        ),
    )
}
