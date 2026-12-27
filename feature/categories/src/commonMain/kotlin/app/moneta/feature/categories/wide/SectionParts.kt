package app.moneta.feature.categories.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

/** The messages of [sources] above the toast of the shell. */
@Composable
internal fun BoxScope.SectionMessages(state: SnackbarHostState, vararg sources: Flow<String>) {
    val all = remember(*sources) { merge(*sources) }
    LaunchedEffect(all) { all.collect { state.showSnackbar(it) } }
    SnackbarHost(state, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 72.dp))
}

/** What the card side says while nothing is shown. */
@Composable
internal fun CardHint(text: String) {
    Text(
        text,
        Modifier.padding(16.dp),
        style = MonetaTheme.typography.bodyMedium,
        color = MonetaTheme.colors.onSurfaceVariant,
    )
}

/** A line of a card: what it is and the value. */
@Composable
internal fun CardLine(label: String, value: String) {
    val colors = MonetaTheme.colors
    Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Text(
            withCurrencyGlyphs(value),
            Modifier.weight(1f),
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurface,
            textAlign = TextAlign.End,
        )
    }
}
