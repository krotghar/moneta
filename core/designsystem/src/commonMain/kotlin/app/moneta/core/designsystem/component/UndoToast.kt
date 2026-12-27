package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.table.LocalApplePlatform
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.designsystem.undo.UndoHistory
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TOAST_MILLIS = 6_000L
private val ToastShape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)

/**
 * The message of the last edit with «Вернуть», on screen about six seconds. The caller places it: at the bottom right
 * of the wide layout, 20 from the edges.
 */
@Composable
fun MtUndoToast(history: UndoHistory, modifier: Modifier = Modifier) = MtUndoToast(history, modifier, TOAST_MILLIS)

@Composable
internal fun MtUndoToast(history: UndoHistory, modifier: Modifier, millis: Long) {
    val notice by history.notice.collectAsState()
    // Outlives the message: the button goes away as soon as the step is taken.
    val scope = rememberCoroutineScope()
    val shown = notice ?: return
    LaunchedEffect(shown) {
        delay(millis)
        history.dismiss(shown)
    }
    val colors = MonetaTheme.colors
    Row(
        modifier
            .widthIn(max = 420.dp)
            .shadow(8.dp, ToastShape)
            .clip(ToastShape)
            .background(colors.inverseSurface)
            .pointerInput(Unit) { detectTapGestures() }
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            withCurrencyGlyphs(shown.text),
            Modifier.weight(1f, fill = false),
            style = MonetaTheme.typography.bodyMedium,
            color = colors.inverseOnSurface,
        )
        if (shown.canUndo) {
            Row(
                Modifier
                    .clip(ToastShape)
                    // Undispatched: the step is out of the history before anything can cancel this.
                    .clickable(role = Role.Button) { scope.launch(start = CoroutineStart.UNDISPATCHED) { history.undo(shown) } }
                    .heightIn(min = denseHeight(24.dp))
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Вернуть", style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.inversePrimary)
                if (!LocalTouchInput.current && !shown.isRetry) KeyHint(undoKeys(), colors.inversePrimary)
            }
        }
    }
}

/** The keys of the undo, as they are named on this platform. */
@Composable
fun undoKeys(): String = commandKey() + " Z"

@Composable
fun commandKey(): String = if (LocalApplePlatform.current) "Cmd" else "Ctrl"
