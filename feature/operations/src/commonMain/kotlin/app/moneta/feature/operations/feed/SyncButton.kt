package app.moneta.feature.operations.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState

/** The sync status button of the feed toolbar: ring while running, counter of the queue, dot on errors. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SyncButton(state: SyncButtonState, onTap: () -> Unit) {
    val colors = MonetaTheme.colors
    val tint = when (state.kind) {
        SyncButtonKind.Running -> colors.primary
        SyncButtonKind.Error, SyncButtonKind.Attention -> colors.error
        SyncButtonKind.Done, SyncButtonKind.Pending -> colors.onSurfaceVariant
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(state.tooltip) } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onTap,
            enabled = state.kind != SyncButtonKind.Running,
            modifier = Modifier.size(48.dp).semantics { contentDescription = state.description },
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                MtIcon(state.icon, tint = tint)
                when (state.kind) {
                    SyncButtonKind.Running -> CircularProgressIndicator(
                        modifier = Modifier.size(36.dp),
                        color = colors.primary,
                        strokeWidth = 2.dp,
                    )
                    SyncButtonKind.Pending -> state.badge?.let { badge ->
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 4.dp)
                                .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                                .background(colors.primary, CircleShape)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(badge, style = MonetaTheme.typography.labelSmall, color = colors.onPrimary)
                        }
                    }
                    // 8 dp dot with a 2 dp surface outline around it (the ring is outside, like box-shadow).
                    SyncButtonKind.Error, SyncButtonKind.Attention -> Box(
                        Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp)
                            .background(colors.surface, CircleShape)
                            .padding(2.dp)
                            .size(8.dp)
                            .background(colors.error, CircleShape),
                    )
                    SyncButtonKind.Done -> Unit
                }
            }
        }
    }
}
