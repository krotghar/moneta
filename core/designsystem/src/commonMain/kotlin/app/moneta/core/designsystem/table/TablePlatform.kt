package app.moneta.core.designsystem.table

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** macOS and iOS, also in a browser: Ctrl+click is the context menu there and Cmd marks rows. */
internal expect val platformIsApple: Boolean

internal val LocalApplePlatform = staticCompositionLocalOf { platformIsApple }

internal expect val platformHasScrollbar: Boolean

@Composable
internal expect fun TableScrollbar(list: LazyListState, modifier: Modifier)
