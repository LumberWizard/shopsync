@file:OptIn(ExperimentalJsExport::class)

package io.github.lumberwizard.shopsync.domain.web

import io.github.lumberwizard.shopsync.domain.ItemDrafts
import io.github.lumberwizard.shopsync.domain.ItemSearch
import io.github.lumberwizard.shopsync.domain.ListRules
import io.github.lumberwizard.shopsync.domain.StarterStores
import io.github.lumberwizard.shopsync.domain.StoreListBuilder
import io.github.lumberwizard.shopsync.domain.StoreTiles
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.Change
import io.github.lumberwizard.shopsync.domain.schema.FieldOp
import io.github.lumberwizard.shopsync.domain.schema.Fields
import io.github.lumberwizard.shopsync.domain.schema.ItemDraft
import io.github.lumberwizard.shopsync.domain.schema.ItemEdit
import io.github.lumberwizard.shopsync.domain.schema.ItemWrites
import io.github.lumberwizard.shopsync.domain.schema.ListSchema
import io.github.lumberwizard.shopsync.domain.schema.StoreDraft
import io.github.lumberwizard.shopsync.domain.schema.StoreWrites

/*
 * The household's stores and items for the web app. The page feeds in Firestore snapshots; this keeps the parsed
 * models and answers with plain view objects, and builds every write, so all list rules stay in the shared code.
 */

@JsExport
class WebStore(
    val id: String,
    val name: String,
    /** `CATEGORY` or `STORE`. */
    val kind: String,
    val includes: Array<String>,
    val archived: Boolean,
    val starter: String?,
)

@JsExport
class WebItem(
    val id: String,
    val name: String,
    val storeIds: Array<String>,
    val unit: String?,
    val defaultQty: Double?,
    val note: String?,
    val onList: Boolean,
    val needQty: Double?,
    /** Set when this time it's listed only at these stores. */
    val onlyStores: Array<String>?,
    val purchaseCount: Int,
)

@JsExport
class WebTile(
    val store: WebStore,
    val count: Int,
)

@JsExport
class WebRow(
    val item: WebItem,
    /** `NORMAL`, `LOW` or `URGENT` (stock, from milestone 6). */
    val urgency: String,
)

@JsExport
class WebImportRow(
    val name: String,
    val qty: Double?,
    /** The existing item, or null for a new one. */
    val matchId: String?,
    val storeIds: Array<String>,
)

/** A write and its undo, as plain objects (see [WebLists] for the field format). */
@JsExport
class WebChange(
    val update: Any,
    val undo: Any,
)

/**
 * Writes come back as plain objects: field name → value, where `{"__op": "delete"}` and
 * `{"__op": "increment", "by": n}` stand for Firestore's deleteField() and increment(n).
 *
 * One facade object for the page, so it has as many functions as the web app has questions and writes.
 */
@Suppress("TooManyFunctions")
@JsExport
class WebLists {
    private var stores: List<Store> = emptyList()
    private var storesById: Map<String, Store> = emptyMap()
    private var items: List<Item> = emptyList()
    private var itemsById: Map<String, Item> = emptyMap()

    /** [data] holds each document's data, in the same order as [ids]. */
    fun setStores(ids: Array<String>, data: Array<Any?>) {
        stores = ids.mapIndexed { index, id -> ListSchema.store(id, documentMap(data[index]).orEmpty()) }
        storesById = stores.associateBy { it.id }
    }

    fun setItems(ids: Array<String>, data: Array<Any?>) {
        items = ids.mapIndexed { index, id -> ListSchema.item(id, documentMap(data[index]).orEmpty()) }
        itemsById = items.associateBy { it.id }
    }

    /** Active stores in the household's order. */
    fun stores(): Array<WebStore> = StoreTiles.ordered(stores).map(::web).toTypedArray()

    fun archivedStores(): Array<WebStore> = stores.filter { it.archived }.map(::web).toTypedArray()

    fun store(id: String): WebStore? = storesById[id]?.let(::web)

    fun tiles(): Array<WebTile> =
        StoreTiles
            .build(stores, items)
            .map { WebTile(web(it.store), it.count) }
            .toTypedArray()

    /** What to buy at [storeId], in walking order. */
    fun storeList(storeId: String, nowMillis: Double): Array<WebRow> =
        StoreListBuilder
            .build(items, storeId, storesById, currentTripId = null, nowMillis = nowMillis.toLong())
            .toBuy
            .map { WebRow(web(it.item), it.appearance.urgency.name) }
            .toTypedArray()

    fun allNeeded(): Array<WebRow> =
        StoreTiles
            .allNeeded(items)
            .map { WebRow(web(it), ListRules.stockUrgency(it).name) }
            .toTypedArray()

    fun item(id: String): WebItem? = itemsById[id]?.let(::web)

    /** Autocomplete over the catalog. */
    fun search(query: String, limit: Int): Array<WebItem> =
        ItemSearch.search(items, query, limit).map(::web).toTypedArray()

    /** The catalog item with this name, ignoring case, accents and niqqud. */
    fun findExact(name: String): WebItem? = ItemSearch.findExact(items, name)?.let(::web)

    fun suggestedStores(): Array<WebStore> = ItemDrafts.suggestedStores(items, stores).map(::web).toTypedArray()

    fun missingStarters(): Array<String> = StarterStores.missing(stores.map { it.starter }).toTypedArray()

    fun importRows(text: String, defaultStoreIds: Array<String>): Array<WebImportRow> =
        ItemDrafts
            .importRows(text, items, defaultStoreIds.toSet())
            .map { WebImportRow(it.entry.name, it.entry.qty, it.match?.id, it.storeIds.sorted().toTypedArray()) }
            .toTypedArray()

    fun nextSortOrder(): Int = (stores.maxOfOrNull { it.sortOrder } ?: -1) + 1

    /** A new store at [sortOrder] (usually [nextSortOrder]); [starter] is its StarterStores key, if any. */
    fun newStore(
        name: String,
        kind: String,
        includes: Array<String>,
        sortOrder: Int,
        nowMillis: Double,
        starter: String?,
    ): Any =
        toJs(
            StoreWrites.newStore(
                StoreDraft(name, kind(kind), includes.toSet(), starter),
                sortOrder,
                nowMillis.toLong(),
            ),
        )

    fun editStore(name: String, kind: String, includes: Array<String>): Any =
        toJs(StoreWrites.editStore(name, kind(kind), includes.toSet()))

    fun archiveStore(archived: Boolean): Any = toJs(StoreWrites.archiveStore(archived))

    fun sortOrder(order: Int): Any = toJs(StoreWrites.sortOrder(order))

    fun storeUsed(nowMillis: Double): Any = toJs(StoreWrites.storeUsed(nowMillis.toLong()))

    /**
     * Puts [name] on the list at [storeIds]: a new catalog item, or (when the name matches one) that item, whose
     * usual stores grow unless [onlyThisTime]. Returns the item id to write to, null for a new document, and the
     * fields.
     */
    fun addItem(
        name: String,
        storeIds: Array<String>,
        qty: Double?,
        note: String?,
        onlyThisTime: Boolean,
        uid: String,
        nowMillis: Double,
    ): WebItemWrite {
        val draft = ItemDraft(name, storeIds.toSet(), qty, note, onlyThisTime)
        val existing = ItemSearch.findExact(items, name)
        return if (existing == null) {
            WebItemWrite(null, toJs(ItemWrites.newItem(draft, uid, nowMillis.toLong())))
        } else {
            WebItemWrite(existing.id, toJs(ItemWrites.addToList(existing, draft, uid, nowMillis.toLong())))
        }
    }

    fun editItem(
        itemId: String,
        name: String,
        storeIds: Array<String>,
        unit: String?,
        defaultQty: Double?,
        note: String?,
    ): Any? {
        val item = itemsById[itemId] ?: return null
        return toJs(ItemWrites.editItem(item, ItemEdit(name, storeIds.toList(), unit, defaultQty, note)))
    }

    fun checkOff(itemId: String, storeId: String?, nowMillis: Double): WebChange? =
        itemsById[itemId]?.let { web(ItemWrites.checkOff(it, storeId, nowMillis.toLong())) }

    fun removeFromList(itemId: String): WebChange? = itemsById[itemId]?.let { web(ItemWrites.removeFromList(it)) }
}

/** Fields for one item write; [itemId] is null when a new item document should be created. */
@JsExport
class WebItemWrite(
    val itemId: String?,
    val fields: Any,
)

private fun kind(value: String): Store.Kind =
    if (value == Store.Kind.STORE.name) Store.Kind.STORE else Store.Kind.CATEGORY

private fun web(store: Store) =
    WebStore(
        id = store.id,
        name = store.name,
        kind = store.kind.name,
        includes = store.includes.sorted().toTypedArray(),
        archived = store.archived,
        starter = store.starter,
    )

private fun web(item: Item) =
    WebItem(
        id = item.id,
        name = item.name,
        storeIds = item.storeRules.map { it.storeId }.toTypedArray(),
        unit = item.unit,
        defaultQty = item.defaultQty,
        note = item.note,
        onList = item.need != null,
        needQty = item.need?.qty,
        onlyStores =
            item.need
                ?.onlyStores
                ?.sorted()
                ?.toTypedArray(),
        purchaseCount = item.purchaseCount,
    )

private fun web(change: Change) = WebChange(toJs(change.update), toJs(change.undo))

/** Kotlin write fields → a plain JavaScript object, with [FieldOp]s as `{"__op": …}` markers. */
private fun toJs(fields: Fields): Any = jsValue(fields) ?: js("({})")

private fun jsValue(value: Any?): Any? =
    when (value) {
        null, is String, is Boolean -> {
            value
        }

        is Number -> {
            value.toDouble()
        }

        FieldOp.Delete -> {
            jsObject(mapOf("__op" to "delete"))
        }

        is FieldOp.Increment -> {
            jsObject(mapOf("__op" to "increment", "by" to value.by.toDouble()))
        }

        is Map<*, *> -> {
            jsObject(value.entries.associate { (key, item) -> key.toString() to jsValue(item) })
        }

        is Collection<*> -> {
            value.map(::jsValue).toTypedArray()
        }

        else -> {
            value.toString()
        }
    }

private fun jsObject(entries: Map<String, Any?>): Any {
    val result: dynamic = js("({})")
    for ((key, value) in entries) result[key] = value
    return result.unsafeCast<Any>()
}
