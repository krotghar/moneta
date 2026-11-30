package app.moneytracker.feature.imports.ui

import androidx.compose.ui.platform.Clipboard

internal actual suspend fun Clipboard.readPlainText(): String? {
    val data = getClipEntry()?.clipData ?: return null
    if (data.itemCount == 0) return null
    return data.getItemAt(0).text?.toString()
}
