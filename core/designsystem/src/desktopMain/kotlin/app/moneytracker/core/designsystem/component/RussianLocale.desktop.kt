package app.moneytracker.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import java.util.Locale

@Composable
internal actual fun RussianLocale(content: @Composable () -> Unit) {
    val previous = remember {
        Locale.getDefault().also { Locale.setDefault(Locale.forLanguageTag("ru-RU")) }
    }
    DisposableEffect(Unit) { onDispose { Locale.setDefault(previous) } }
    content()
}
