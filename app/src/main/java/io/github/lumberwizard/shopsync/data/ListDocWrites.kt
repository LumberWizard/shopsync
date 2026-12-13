package io.github.lumberwizard.shopsync.data

import io.github.lumberwizard.shopsync.domain.ItemSearch
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.schema.Change
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ItemDraft
import io.github.lumberwizard.shopsync.domain.schema.ItemWrites
import io.github.lumberwizard.shopsync.domain.schema.StoreWrites

/** A batch to write now and the batch that reverts it. */
data class Undoable(
    val writes: List<DocWrite>,
    val undo: List<DocWrite>,
)

/** The document writes behind each list action, shared by the screens. */
object ListDocWrites {
    private const val ITEMS = HouseholdCollections.ITEMS
    private const val STORES = HouseholdCollections.STORES

    /** Puts [draft] on the list: the catalog item with the same name if there is one, else a new item. */
    fun add(catalog: List<Item>, draft: ItemDraft, scope: ListScope, nowMillis: Long): DocWrite {
        val existing = ItemSearch.findExact(catalog, draft.name)
        return if (existing == null) {
            DocWrite.Create(ITEMS, ItemWrites.newItem(draft, scope.uid, nowMillis))
        } else {
            DocWrite.Update(ITEMS, existing.id, ItemWrites.addToList(existing, draft, scope.uid, nowMillis))
        }
    }

    /** Checks [item] off as bought; at a store, that store also moves up on Home. */
    fun checkOff(item: Item, storeId: String?, nowMillis: Long): Undoable {
        val change = ItemWrites.checkOff(item, storeId, nowMillis)
        val storeUsed = storeId?.let { DocWrite.Update(STORES, it, StoreWrites.storeUsed(nowMillis)) }
        val writes = listOfNotNull(itemUpdate(item, change.update), storeUsed)
        return Undoable(writes, listOf(itemUpdate(item, change.undo)))
    }

    fun removeFromList(item: Item): Undoable {
        val change: Change = ItemWrites.removeFromList(item)
        return Undoable(listOf(itemUpdate(item, change.update)), listOf(itemUpdate(item, change.undo)))
    }

    private fun itemUpdate(item: Item, fields: Map<String, Any?>) = DocWrite.Update(ITEMS, item.id, fields)
}
