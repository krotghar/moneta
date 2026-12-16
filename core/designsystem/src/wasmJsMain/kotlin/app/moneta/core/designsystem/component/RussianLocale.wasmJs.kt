package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable

// The browser locale is not switched: the date picker follows the browser's language.
@Composable
internal actual fun RussianLocale(content: @Composable () -> Unit) = content()
