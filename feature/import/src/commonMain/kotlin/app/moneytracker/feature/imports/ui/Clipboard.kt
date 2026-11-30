package app.moneytracker.feature.imports.ui

import androidx.compose.ui.platform.Clipboard

/** Plain text of the first clipboard item, or `null` when the clipboard is empty or holds something else. */
internal expect suspend fun Clipboard.readPlainText(): String?
