package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.KeyEvent

/** AWT sends a repeated press just like the first one. */
internal actual val KeyEvent.isRepeat: Boolean? get() = null
