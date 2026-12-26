package app.moneta.core.designsystem.component

internal actual fun capturePageKeys(isReady: (inputText: String) -> Boolean, onKey: (EarlyKey) -> Unit): () -> Unit = {}

internal actual val capturesPageKeys: Boolean = false
