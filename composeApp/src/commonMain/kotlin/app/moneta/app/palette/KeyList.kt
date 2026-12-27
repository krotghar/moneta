package app.moneta.app.palette

internal data class KeyLine(val keys: String, val action: String)

/** Only what works today; a key that appears or goes changes this list. */
internal val keyList = listOf(
    KeyLine("N", "новая операция строкой"),
    KeyLine("1 … 5", "разделы"),
    KeyLine("Ctrl K", "перейти или сделать"),
    KeyLine("Ctrl Z", "отменить"),
    KeyLine("?", "этот список"),
    KeyLine("↑ ↓", "соседняя строка"),
    KeyLine("/ или Ctrl F", "поиск"),
    KeyLine("C", "категория отмеченных или текущей"),
    KeyLine("Enter", "править сумму"),
    KeyLine("Del", "удалить отмеченные или текущую"),
    KeyLine("[ и ]", "месяц"),
    KeyLine("Shift [ и ]", "соседний отчёт"),
    KeyLine("Пробел", "отметить строку"),
    KeyLine("Shift ↑ ↓", "отметить подряд"),
    KeyLine("Ctrl A", "отметить все показанные"),
    KeyLine("Tab и Shift Tab", "соседнее поле строки"),
    KeyLine("Enter в строке", "сохранить и начать следующую"),
    KeyLine("Ctrl Enter", "сохранить форму"),
    KeyLine("Esc", "снять отметки, закрыть строку или карточку"),
)
