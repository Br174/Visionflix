package com.streamflixreborn.streamflix.utils

/** Use the original identity even when a row was reordered. Never jump to an unrelated item. */
internal object TvPosterPositionPolicy {
    fun restoreIndex(itemId: Long, position: Int, stable: Boolean, count: Int,
                     currentId: (Int) -> Long): Int? {
        if (count <= 0) return null
        return if (stable && itemId != -1L) (0 until count).firstOrNull { currentId(it) == itemId }
        else position.takeIf { it in 0 until count }
    }
}

/** One value per live Fragment instance, even on repeated visits to the same ID. */
internal class VisitMemory<K : Any, V> {
    private val values = java.util.WeakHashMap<K, V>()
    operator fun get(key: K) = values[key]
    operator fun set(key: K, value: V) { values[key] = value }
    fun containsKey(key: K) = values.containsKey(key)
    fun remove(key: K) = values.remove(key)
}
