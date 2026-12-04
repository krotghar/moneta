package app.moneta.feature.backup.ui

import androidx.compose.runtime.Composable
import app.moneta.feature.backup.settings.ColorSource

@Composable
internal fun ColorSourceSheet(selected: ColorSource, onSelect: (ColorSource) -> Unit, onDismiss: () -> Unit) {
    OptionSheet(
        title = "Цвета",
        hint = "Кнопки, фон и акценты. Доход, перерасход и точка на «Бюджете» в любом режиме свои. Виджеты следуют этой настройке.",
        options = listOf(
            ColorSource.Wallpaper to "Как обои",
            ColorSource.Moneta to "moneta",
        ),
        selected = selected,
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}
