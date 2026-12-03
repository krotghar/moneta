package app.moneta.feature.sync

import androidx.compose.runtime.Composable

/** Opens the system share sheet with a text; `null` where there is none (desktop). */
@Composable
internal expect fun rememberTextSharer(): ((String) -> Unit)?
