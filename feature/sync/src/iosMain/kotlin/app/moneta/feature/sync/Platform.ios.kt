package app.moneta.feature.sync

import androidx.compose.runtime.Composable
import platform.UIKit.UIDevice

internal actual fun defaultDeviceName(): String = UIDevice.currentDevice.name

internal actual val isWebTab: Boolean = false

@Composable
internal actual fun rememberTextSharer(): ((String) -> Unit)? = null
