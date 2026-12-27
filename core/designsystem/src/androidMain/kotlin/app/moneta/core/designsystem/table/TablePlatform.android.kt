package app.moneta.core.designsystem.table

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal actual val platformIsApple: Boolean = false

internal actual val platformHasScrollbar: Boolean = false

@Composable
internal actual fun TableScrollbar(list: LazyListState, modifier: Modifier) = Unit
