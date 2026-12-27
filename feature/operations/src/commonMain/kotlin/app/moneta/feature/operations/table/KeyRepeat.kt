package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.KeyEvent

/** Whether a held key sent this press; `null` — the platform does not tell. */
internal expect val KeyEvent.isRepeat: Boolean?
