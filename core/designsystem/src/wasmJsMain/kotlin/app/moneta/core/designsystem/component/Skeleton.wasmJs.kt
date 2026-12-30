@file:OptIn(ExperimentalWasmJsInterop::class)

package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private fun prefersReducedMotion(): Boolean = js("window.matchMedia('(prefers-reduced-motion: reduce)').matches")

@Composable
internal actual fun rememberReducedMotion(): Boolean = remember { prefersReducedMotion() }
