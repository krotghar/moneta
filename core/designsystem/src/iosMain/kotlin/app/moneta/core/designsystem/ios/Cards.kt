package app.moneta.core.designsystem.ios

/** Rows that stand together in a grouped list. [own] — a group with its subcategories: its card is not shared. */
class CardPart<T>(val own: Boolean, val rows: List<(RowPlace) -> T>)

/** The dense list of categories: neighbours share a card, a group has one to itself; the order stays. */
fun <T> List<CardPart<T>>.inCards(): List<List<T>> {
    val cards = mutableListOf<MutableList<(RowPlace) -> T>>()
    var shared = false
    forEach { part ->
        if (shared && !part.own) cards.last() += part.rows else cards += part.rows.toMutableList()
        shared = !part.own
    }
    return cards.map { rows -> rows.mapIndexed { index, row -> row(RowPlace.of(index, rows.size)) } }
}
