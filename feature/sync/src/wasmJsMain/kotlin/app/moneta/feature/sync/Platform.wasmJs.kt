package app.moneta.feature.sync

import androidx.compose.runtime.Composable

internal actual fun defaultDeviceName(): String = "Браузер"

@Composable
internal actual fun rememberTextSharer(): ((String) -> Unit)? = null
