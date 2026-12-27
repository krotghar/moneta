package app.moneta.app.palette

internal data class KeyLine(val keys: String, val action: String)

/** Only what works today; a key that appears or goes changes this list. [command] is «Cmd» or «Ctrl». */
internal fun keyList(command: String): List<KeyLine> = listOf(
    KeyLine("N", "новая операция строкой"),
    KeyLine("1 … 5", "разделы"),
    KeyLine("$command K", "перейти или сделать"),
    KeyLine("$command Z", "отменить"),
    KeyLine("?", "этот список"),
    KeyLine("↑ ↓", "соседняя строка"),
    KeyLine("/ или $command F", "поиск"),
    KeyLine("C", "категория отмеченных или текущей"),
    KeyLine("Enter", "править сумму"),
    KeyLine("Del", "удалить отмеченные или текущую"),
    KeyLine("[ и ]", "месяц"),
    KeyLine("Shift [ и ]", "соседний отчёт"),
    KeyLine("Пробел", "отметить строку"),
    KeyLine("Shift ↑ ↓", "отметить подряд"),
    KeyLine("$command A", "отметить все показанные"),
    KeyLine("Tab и Shift Tab", "соседнее поле строки"),
    KeyLine("Enter в строке", "сохранить и начать следующую"),
    KeyLine("$command Enter", "сохранить форму"),
    KeyLine("Esc", "снять отметки, закрыть строку или карточку"),
)
