package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.model.CartMark
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store

/** Why an item shows on a store's list, and how pressing it is. */
data class Appearance(
    val manual: Boolean,
    val stockTriggered: Boolean,
    val urgency: Urgency,
)

enum class Urgency { NORMAL, LOW, URGENT }

object ListRules {

    /** The store/category ids whose items belong on [storeId]'s list: itself, plus categories a store covers. */
    fun coveredIds(storeId: String, storesById: Map<String, Store>): Set<String> {
        val store = storesById[storeId] ?: return setOf(storeId)
        return if (store.kind == Store.Kind.STORE) store.includes + storeId else setOf(storeId)
    }

    /**
     * Stock urgency regardless of store: [Urgency.URGENT] when at or below the item's lowest threshold,
     * [Urgency.LOW] when at or below any threshold, else [Urgency.NORMAL].
     */
    fun stockUrgency(item: Item): Urgency {
        val stock = item.stock ?: return Urgency.NORMAL
        val thresholds = item.storeRules.mapNotNull { it.stockThreshold }
        if (thresholds.isEmpty()) return Urgency.NORMAL
        return when {
            stock.amount <= thresholds.min() -> Urgency.URGENT
            stock.amount <= thresholds.max() -> Urgency.LOW
            else -> Urgency.NORMAL
        }
    }

    /** Whether and why [item] appears on [storeId]'s list; null if it doesn't. */
    fun appearance(item: Item, storeId: String, storesById: Map<String, Store>): Appearance? {
        val covered = coveredIds(storeId, storesById)

        val manual = item.need?.let { need ->
            val targets = need.onlyStores ?: item.storeRules.map { it.storeId }.toSet()
            targets.any { it in covered }
        } ?: false

        val stock = item.stock
        val stockTriggered = stock != null && item.storeRules.any { rule ->
            rule.storeId in covered && rule.stockThreshold != null && stock.amount <= rule.stockThreshold
        }

        if (!manual && !stockTriggered) return null
        return Appearance(manual = manual, stockTriggered = stockTriggered, urgency = stockUrgency(item))
    }

    /** True if the item should be on the household list at all, at any store. */
    fun isNeeded(item: Item): Boolean =
        item.need != null || (item.stock != null && item.storeRules.any { r ->
            r.stockThreshold != null && item.stock.amount <= r.stockThreshold
        })
}

/** A row on a store's shopping list. */
data class StoreListRow(
    val item: Item,
    val appearance: Appearance,
    /** Marks from carts of *other* trips (someone shopping elsewhere, or a different trip). */
    val otherCarts: List<CartMark>,
)

data class StoreListView(
    /** Still to pick up, most urgent first, then by name. */
    val toBuy: List<StoreListRow>,
    /** Already in the current trip's cart. */
    val inCart: List<StoreListRow>,
)

object StoreListBuilder {

    fun build(
        items: List<Item>,
        storeId: String,
        storesById: Map<String, Store>,
        currentTripId: String?,
        nameKey: (String) -> String = NameKey::of,
    ): StoreListView {
        val toBuy = mutableListOf<StoreListRow>()
        val inCart = mutableListOf<StoreListRow>()
        for (item in items) {
            val inThisCart = currentTripId != null && item.inCart.containsKey(currentTripId)
            // An item already in this trip's cart stays visible even if it no longer "needs" buying.
            val appearance = ListRules.appearance(item, storeId, storesById)
                ?: when {
                    inThisCart -> Appearance(manual = true, stockTriggered = false, urgency = Urgency.NORMAL)
                    else -> continue
                }
            val others = item.inCart.values.filter { it.tripId != currentTripId }
            val row = StoreListRow(item, appearance, others)
            if (inThisCart) inCart += row else toBuy += row
        }
        val order = compareBy<StoreListRow>(
            { -it.appearance.urgency.ordinal },
            // Items someone else already has in their cart sink to the bottom of the to-buy list.
            { if (it.otherCarts.isEmpty()) 0 else 1 },
            { nameKey(it.item.name) },
        )
        return StoreListView(toBuy.sortedWith(order), inCart.sortedBy { nameKey(it.item.name) })
    }
}
