package app.moneta.core.rates.net

internal actual fun Throwable.isFatalOnPlatform(): Boolean = this is Error
