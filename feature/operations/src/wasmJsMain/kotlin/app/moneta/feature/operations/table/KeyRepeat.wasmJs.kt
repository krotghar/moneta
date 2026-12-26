package app.moneta.feature.operations.table

import androidx.compose.ui.dom.domEventOrNull
import androidx.compose.ui.input.key.KeyEvent

internal actual val KeyEvent.isRepeat: Boolean? get() = domEventOrNull?.repeat
