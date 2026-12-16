package app.moneta.core.analytics

/**
 * `MutableMap.merge` for non-JVM targets: on Android and desktop the JVM member `Map.merge` wins over this
 * extension, in the browser (wasm) this one is used.
 */
@Suppress("EXTENSION_SHADOWED_BY_MEMBER")
internal inline fun <K, V : Any> MutableMap<K, V>.merge(key: K, value: V, remapping: (V, V) -> V): V {
    val merged = get(key)?.let { remapping(it, value) } ?: value
    put(key, merged)
    return merged
}
