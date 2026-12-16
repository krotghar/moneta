package app.moneta.feature.sync

import android.os.Build

internal actual fun defaultDeviceName(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Телефон"

internal actual val isWebTab: Boolean = false
