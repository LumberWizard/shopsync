package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.ItemDraft

/** A store on Home, with how many items are on its list. */
data class StoreTile(
    val store: Store,
    val count: Int,
)

object StoreTiles {
    /** Active stores, recently used first, then in the household's own order. */
    fun build(stores: List<Store>, items: List<Item>): List<StoreTile> {
        val byId = stores.associateBy { it.id }
        return stores
            .filterNot { it.archived }
            .sortedWith(compareBy({ -(it.lastUsedAtMillis ?: 0) }, { it.sortOrder }, { NameKey.of(it.name) }))
            .map { store -> StoreTile(store, items.count { ListRules.appearance(it, store.id, byId) != null }) }
    }

    /** Everything on the household list, at any store, by name. */
    fun allNeeded(items: List<Item>): List<Item> = items.filter(ListRules::isNeeded).sortedBy { NameKey.of(it.name) }

    /** Active stores in the household's order, for pickers and the Stores screen. */
    fun ordered(stores: List<Store>): List<Store> =
        stores.filterNot { it.archived }.sortedWith(compareBy({ it.sortOrder }, { NameKey.of(it.name) }))
}

/** Common categories a new household can add in one tap; each app names them in its own language. */
object StarterStores {
    val KEYS: List<String> = listOf("supermarket", "greengrocer", "pharmacy", "bakery", "hardware")

    /** The starter keys not yet added ([existing] holds the `starter` field of current stores). */
    fun missing(existing: Collection<String?>): List<String> = KEYS - existing.filterNotNull().toSet()
}

/** One row of the import preview: a parsed entry, its catalog match and where it'll be listed. */
data class ImportRow(
    val entry: ListParser.Entry,
    /** The existing item with the same name, if any. */
    val match: Item?,
    val storeIds: Set<String>,
)

object ItemDrafts {
    /**
     * Preview rows for pasted text. A known item keeps its usual stores; a new one gets [defaultStoreIds] (the
     * store whose list the import started from, or none).
     */
    fun importRows(text: String, catalog: List<Item>, defaultStoreIds: Set<String>): List<ImportRow> {
        val keys = catalog.map { NameKey.of(it.name) }.toSet()
        return ListParser.parse(text) { NameKey.of(it) in keys }.map { entry ->
            val match = ItemSearch.findExact(catalog, entry.name)
            ImportRow(entry, match, match?.storeRules?.map { it.storeId }?.toSet() ?: defaultStoreIds)
        }
    }

    fun draft(row: ImportRow): ItemDraft =
        ItemDraft(name = row.entry.name, storeIds = row.storeIds, qty = row.entry.qty)

    /** The stores to suggest for a new item: the ones most items are bought at, most first. */
    fun suggestedStores(catalog: List<Item>, stores: List<Store>, limit: Int = 4): List<Store> {
        val uses = catalog.flatMap { item -> item.storeRules.map { it.storeId } }.groupingBy { it }.eachCount()
        return StoreTiles.ordered(stores).sortedByDescending { uses[it.id] ?: 0 }.take(limit)
    }
}
