package io.github.lumberwizard.shopsync.domain.schema

import io.github.lumberwizard.shopsync.domain.NameKey
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Need
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.model.StoreRule

/** A server-side operation inside a write, which each app maps to its Firestore SDK's own sentinel. */
sealed interface FieldOp {
    data class Increment(
        val by: Long,
    ) : FieldOp

    data object Delete : FieldOp
}

/**
 * Fields for one document write: top-level field name → a plain value (string, number, boolean, null, list, map)
 * or a [FieldOp]. Built here so both apps write exactly the same shapes, which firestore.rules checks.
 */
typealias Fields = Map<String, Any?>

/** An update and the update that undoes it. */
data class Change(
    val update: Fields,
    val undo: Fields,
)

/** What to put on the list: a name with its stores, from the Add screen, a quick add or an import. */
data class ItemDraft(
    val name: String,
    val storeIds: Set<String>,
    val qty: Double? = null,
    val note: String? = null,
    /** For an existing item: list it at [storeIds] this time without changing where it's usually bought. */
    val onlyThisTime: Boolean = false,
)

/** Edits from the item screen. Stock thresholds on kept stores survive. */
data class ItemEdit(
    val name: String,
    val storeIds: List<String>,
    val unit: String?,
    val defaultQty: Double?,
    val note: String?,
)

/** A store or category to create. */
data class StoreDraft(
    val name: String,
    val kind: Store.Kind,
    val includes: Set<String> = emptySet(),
    /** The StarterStores key it was added as, if any. */
    val starter: String? = null,
)

object StoreWrites {
    fun newStore(draft: StoreDraft, sortOrder: Int, nowMillis: Long): Fields =
        buildMap {
            put(StoreFields.NAME, draft.name.trim())
            put(StoreFields.KIND, draft.kind.name)
            put(StoreFields.INCLUDES, if (draft.kind == Store.Kind.STORE) draft.includes.sorted() else emptyList())
            put(StoreFields.SORT_ORDER, sortOrder)
            put(StoreFields.ARCHIVED, false)
            put(StoreFields.CREATED_AT, nowMillis)
            draft.starter?.let { put(StoreFields.STARTER, it) }
        }

    fun editStore(name: String, kind: Store.Kind, includes: Set<String>): Fields =
        mapOf(
            StoreFields.NAME to name.trim(),
            StoreFields.KIND to kind.name,
            StoreFields.INCLUDES to if (kind == Store.Kind.STORE) includes.sorted() else emptyList(),
        )

    fun archiveStore(archived: Boolean): Fields = mapOf(StoreFields.ARCHIVED to archived)

    fun sortOrder(order: Int): Fields = mapOf(StoreFields.SORT_ORDER to order)

    /** Goes in the same batch as a check-off, so Home can show recently used stores first. */
    fun storeUsed(nowMillis: Long): Fields = mapOf(StoreFields.LAST_USED_AT to nowMillis)
}

object ItemWrites {
    /** A new catalog item, already on the list. */
    fun newItem(draft: ItemDraft, uid: String, nowMillis: Long): Fields {
        val name = draft.name.trim()
        return buildMap {
            put(ItemFields.NAME, name)
            put(ItemFields.NAME_KEY, NameKey.of(name))
            put(ItemFields.STORE_RULES, draft.storeIds.sorted().map { ruleFields(StoreRule(it)) })
            draft.note
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { put(ItemFields.NOTE, it) }
            put(ItemFields.NEED, needFields(Need(qty = draft.qty), uid, nowMillis))
            put(ItemFields.PURCHASE_COUNT, 0)
            put(ItemFields.CREATED_AT, nowMillis)
        }
    }

    /**
     * Puts an existing item on the list (again). Its usual stores grow by any new ones chosen, unless this is a
     * one-off, which only lists it at the chosen stores this time.
     */
    fun addToList(item: Item, draft: ItemDraft, uid: String, nowMillis: Long): Fields =
        buildMap {
            val oneOff = draft.onlyThisTime && draft.storeIds.isNotEmpty()
            val need = Need(qty = draft.qty, onlyStores = if (oneOff) draft.storeIds else null)
            put(ItemFields.NEED, needFields(need, uid, nowMillis))
            val known = item.storeRules.map { it.storeId }.toSet()
            if (!oneOff && !known.containsAll(draft.storeIds)) {
                val added = (draft.storeIds - known).sorted().map { StoreRule(it) }
                put(ItemFields.STORE_RULES, (item.storeRules + added).map(::ruleFields))
            }
            draft.note
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { put(ItemFields.NOTE, it) }
        }

    fun editItem(item: Item, edit: ItemEdit): Fields {
        val thresholds = item.storeRules.associate { it.storeId to it.stockThreshold }
        val name = edit.name.trim()
        return mapOf(
            ItemFields.NAME to name,
            ItemFields.NAME_KEY to NameKey.of(name),
            ItemFields.STORE_RULES to edit.storeIds.distinct().map { ruleFields(StoreRule(it, thresholds[it])) },
            ItemFields.UNIT to (edit.unit?.trim()?.takeIf { it.isNotEmpty() } ?: FieldOp.Delete),
            ItemFields.DEFAULT_QTY to (edit.defaultQty ?: FieldOp.Delete),
            ItemFields.NOTE to (edit.note?.trim()?.takeIf { it.isNotEmpty() } ?: FieldOp.Delete),
        )
    }

    /** Takes the item off the list without counting a purchase. */
    fun removeFromList(item: Item): Change =
        Change(
            update = mapOf(ItemFields.NEED to FieldOp.Delete),
            undo = mapOf(ItemFields.NEED to restore(item.need)),
        )

    /**
     * Checks [item] off as bought at [storeId] (until carts arrive): off the list, one more purchase. The undo
     * restores exactly what was there; the count moves by one either way, which the rules require. With no
     * [storeId] (from the list of everything) the last store bought at stays as it was.
     */
    fun checkOff(item: Item, storeId: String?, nowMillis: Long): Change =
        Change(
            update =
                buildMap {
                    put(ItemFields.NEED, FieldOp.Delete)
                    put(ItemFields.PURCHASE_COUNT, FieldOp.Increment(1))
                    put(ItemFields.LAST_BOUGHT_AT, nowMillis)
                    storeId?.let { put(ItemFields.LAST_BOUGHT_STORE, it) }
                },
            undo =
                buildMap {
                    put(ItemFields.NEED, restore(item.need))
                    put(ItemFields.PURCHASE_COUNT, FieldOp.Increment(-1))
                    put(ItemFields.LAST_BOUGHT_AT, item.lastBoughtAtMillis ?: FieldOp.Delete)
                    if (storeId != null) put(ItemFields.LAST_BOUGHT_STORE, item.lastBoughtStore ?: FieldOp.Delete)
                },
        )

    private fun restore(need: Need?): Any = need?.let { needFields(it, it.addedBy, it.addedAtMillis) } ?: FieldOp.Delete

    private fun needFields(need: Need, uid: String?, atMillis: Long): Map<String, Any?> =
        buildMap {
            need.qty?.let { put(NeedFields.QTY, it) }
            need.onlyStores?.let { put(NeedFields.ONLY_STORES, it.sorted()) }
            uid?.let { put(NeedFields.ADDED_BY, it) }
            put(NeedFields.ADDED_AT, atMillis)
        }

    private fun ruleFields(rule: StoreRule): Map<String, Any?> =
        buildMap {
            put(NeedFields.STORE_ID, rule.storeId)
            rule.stockThreshold?.let { put(NeedFields.STOCK_THRESHOLD, it) }
        }
}
