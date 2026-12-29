package app.moneta.feature.sync

import androidx.compose.runtime.Composable
import platform.UIKit.UIDevice

/** iOS tells apps «iPhone» instead of the name the owner gave. */
internal actual fun defaultDeviceName(): String = UIDevice.currentDevice.name

internal actual val isWebTab: Boolean = false

/** The invitation is shared by the native sheet. */
@Composable
internal actual fun rememberTextSharer(): ((String) -> Unit)? = null
