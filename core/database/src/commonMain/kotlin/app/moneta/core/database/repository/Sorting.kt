package app.moneta.core.database.repository

internal fun <T> List<T>.sortedByName(name: (T) -> String): List<T> =
    sortedWith(compareBy({ name(it).lowercase() }, { name(it) }))
