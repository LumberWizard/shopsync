package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.model.Item

/** Autocomplete over the household's item catalog. */
object ItemSearch {
    /**
     * Items whose name starts with [query], or has a word starting with it, best matches first:
     * exact name, then whole-name prefix, then word prefix; ties broken by how often the item was bought.
     */
    fun search(items: List<Item>, query: String, limit: Int = 8): List<Item> {
        val q = NameKey.of(query)
        if (q.isEmpty()) return emptyList()
        return items
            .mapNotNull { item ->
                val key = NameKey.of(item.name)
                val rank =
                    when {
                        key == q -> 0
                        key.startsWith(q) -> 1
                        key.split(' ').any { it.startsWith(q) } -> 2
                        else -> return@mapNotNull null
                    }
                Triple(item, rank, key)
            }.sortedWith(compareBy({ it.second }, { -it.first.purchaseCount }, { it.third }))
            .take(limit)
            .map { it.first }
    }

    /** The existing catalog item with the same normalized name, so re-adding reuses its remembered stores. */
    fun findExact(items: List<Item>, name: String): Item? {
        val key = NameKey.of(name)
        return items.firstOrNull { NameKey.of(it.name) == key }
    }
}
