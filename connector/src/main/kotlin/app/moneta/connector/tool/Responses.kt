package app.moneta.connector.tool

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Меньше 150 000 символов Claude и с запасом под 25 000 токенов Claude Code на кириллице. */
internal const val MAX_RESPONSE_CHARS = 40_000

/** Запас под остальные поля ответа. */
private const val RESERVE_CHARS = 2_000

/**
 * Кладёт в ответ массив [name] из стольких [items], сколько влезает в предел. Если показано меньше [total] (не влезло
 * или [items] — только страница), добавляет `truncated`, `shown` и `total`. Один список на ответ.
 */
internal fun JsonObjectBuilder.boundedList(name: String, items: List<JsonElement>, total: Int = items.size) {
    var size = 0
    var shown = 0
    putJsonArray(name) {
        for (item in items) {
            size += item.toString().length + 1
            if (size > MAX_RESPONSE_CHARS - RESERVE_CHARS) break
            add(item)
            shown++
        }
    }
    if (shown < total) {
        put("truncated", true)
        put("shown", shown)
        put("total", total)
    }
}
