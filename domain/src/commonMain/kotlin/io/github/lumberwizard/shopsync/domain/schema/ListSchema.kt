package io.github.lumberwizard.shopsync.domain.schema

import io.github.lumberwizard.shopsync.domain.model.CartMark
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Need
import io.github.lumberwizard.shopsync.domain.model.Stock
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.model.StoreRule
import io.github.lumberwizard.shopsync.domain.model.UnavailableMark

/**
 * Reads store and item documents, handed over as plain maps (timestamps as epoch millis). Missing or malformed
 * fields get defaults, so a document written by a newer app version never breaks an older one.
 */
object ListSchema {
    fun store(id: String, data: Map<String, Any?>): Store =
        Store(
            id = id,
            name = data.string(StoreFields.NAME).orEmpty(),
            kind = if (data[StoreFields.KIND] == Store.Kind.STORE.name) Store.Kind.STORE else Store.Kind.CATEGORY,
            includes = data.strings(StoreFields.INCLUDES).toSet(),
            sortOrder = data.number(StoreFields.SORT_ORDER)?.toInt() ?: 0,
            archived = data[StoreFields.ARCHIVED] == true,
            walkOrder = data.mapAt(StoreFields.WALK_ORDER).numbers(),
            lastUsedAtMillis = data.number(StoreFields.LAST_USED_AT)?.toLong(),
            starter = data.string(StoreFields.STARTER),
        )

    fun item(id: String, data: Map<String, Any?>): Item =
        Item(
            id = id,
            name = data.string(ItemFields.NAME).orEmpty(),
            storeRules = data.listAt(ItemFields.STORE_RULES).mapNotNull(::storeRule).distinctBy { it.storeId },
            unit = data.string(ItemFields.UNIT),
            defaultQty = data.number(ItemFields.DEFAULT_QTY)?.toDouble(),
            note = data.string(ItemFields.NOTE),
            stock = (data[ItemFields.STOCK] as? Map<*, *>)?.let(::stock),
            need = (data[ItemFields.NEED] as? Map<*, *>)?.let(::need),
            inCart = data.mapAt(ItemFields.IN_CART).cartMarks(),
            unavailableAt = data.mapAt(ItemFields.UNAVAILABLE_AT).unavailableMarks(),
            purchaseCount = data.number(ItemFields.PURCHASE_COUNT)?.toInt() ?: 0,
            lastBoughtAtMillis = data.number(ItemFields.LAST_BOUGHT_AT)?.toLong(),
            lastBoughtStore = data.string(ItemFields.LAST_BOUGHT_STORE),
        )

    private fun storeRule(value: Any?): StoreRule? {
        val map = value as? Map<*, *>
        val storeId = map?.get(NeedFields.STORE_ID) as? String
        return storeId?.let { StoreRule(it, (map[NeedFields.STOCK_THRESHOLD] as? Number)?.toDouble()) }
    }

    private fun need(map: Map<*, *>): Need =
        Need(
            qty = (map[NeedFields.QTY] as? Number)?.toDouble(),
            onlyStores = (map[NeedFields.ONLY_STORES] as? List<*>)?.filterIsInstance<String>()?.toSet(),
            addedBy = map[NeedFields.ADDED_BY] as? String,
            addedAtMillis = (map[NeedFields.ADDED_AT] as? Number)?.toLong() ?: 0,
        )

    private fun stock(map: Map<*, *>): Stock? {
        val amount = (map["amount"] as? Number)?.toDouble() ?: return null
        return Stock(
            mode = if (map["mode"] == Stock.Mode.LEVEL.name) Stock.Mode.LEVEL else Stock.Mode.COUNT,
            amount = amount,
            unit = map["unit"] as? String,
            step = (map["step"] as? Number)?.toDouble() ?: 1.0,
        )
    }
}

private fun Map<*, *>.cartMarks(): Map<String, CartMark> =
    entries
        .mapNotNull { (tripId, value) ->
            val mark = value as? Map<*, *>
            val storeId = mark?.get("storeId") as? String
            val by = mark?.get("by") as? String
            if (tripId !is String || storeId == null || by == null) return@mapNotNull null
            tripId to
                CartMark(
                    tripId = tripId,
                    storeId = storeId,
                    by = by,
                    qty = (mark["qty"] as? Number)?.toDouble(),
                    atMillis = (mark["at"] as? Number)?.toLong() ?: 0,
                )
        }.toMap()

private fun Map<*, *>.unavailableMarks(): Map<String, UnavailableMark> =
    entries
        .mapNotNull { (storeId, value) ->
            val mark = value as? Map<*, *>
            val by = mark?.get("by") as? String
            val at = (mark?.get("at") as? Number)?.toLong()
            if (storeId !is String || by == null || at == null) null else storeId to UnavailableMark(by, at)
        }.toMap()

private fun Map<*, *>.numbers(): Map<String, Double> =
    entries
        .mapNotNull { (key, value) ->
            if (key is String && value is Number) key to value.toDouble() else null
        }.toMap()

private fun Map<String, Any?>.string(key: String): String? = this[key] as? String

private fun Map<String, Any?>.number(key: String): Number? = this[key] as? Number

private fun Map<String, Any?>.listAt(key: String): List<*> = (this[key] as? List<*>).orEmpty()

private fun Map<String, Any?>.strings(key: String): List<String> = listAt(key).filterIsInstance<String>()

private fun Map<String, Any?>.mapAt(key: String): Map<*, *> = (this[key] as? Map<*, *>).orEmpty()
