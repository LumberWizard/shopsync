package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.model.CartMark
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.model.UnavailableMark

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
        val amount = item.stock?.amount
        val thresholds = item.storeRules.mapNotNull { it.stockThreshold }
        return when {
            amount == null || thresholds.isEmpty() -> Urgency.NORMAL
            amount <= thresholds.min() -> Urgency.URGENT
            amount <= thresholds.max() -> Urgency.LOW
            else -> Urgency.NORMAL
        }
    }

    /** Whether and why [item] appears on [storeId]'s list; null if it doesn't. */
    fun appearance(item: Item, storeId: String, storesById: Map<String, Store>): Appearance? {
        val covered = coveredIds(storeId, storesById)

        val manual =
            item.need?.let { need ->
                val targets = need.onlyStores ?: item.storeRules.map { it.storeId }.toSet()
                targets.any { it in covered }
            } ?: false

        val stock = item.stock
        val stockTriggered =
            stock != null &&
                item.storeRules.any { rule ->
                    rule.storeId in covered && rule.stockThreshold != null && stock.amount <= rule.stockThreshold
                }

        if (!manual && !stockTriggered) return null
        return Appearance(manual = manual, stockTriggered = stockTriggered, urgency = stockUrgency(item))
    }

    /** True if the item should be on the household list at all, at any store. */
    fun isNeeded(item: Item): Boolean =
        item.need != null || (
            item.stock != null &&
                item.storeRules.any { r ->
                    r.stockThreshold != null && item.stock.amount <= r.stockThreshold
                }
        )
}

/** A row on a store's shopping list. */
data class StoreListRow(
    val item: Item,
    val appearance: Appearance,
    /** Marks from carts of *other* trips (someone shopping elsewhere, or a different trip). */
    val otherCarts: List<CartMark>,
    /** Other stores where the item was recently found out of stock, store id → mark. */
    val unavailableElsewhere: Map<String, UnavailableMark>,
)

data class StoreListView(
    /** Still to pick up, in the store's walking order. */
    val toBuy: List<StoreListRow>,
    /** Already in the current trip's cart. */
    val inCart: List<StoreListRow>,
    /** Recently found out of stock at this store. */
    val notHere: List<StoreListRow>,
)

object StoreListBuilder {
    /** How long an "out of stock here" mark counts. */
    const val UNAVAILABLE_TTL_MILLIS: Long = 48L * 60 * 60 * 1000

    fun isRecent(mark: UnavailableMark, nowMillis: Long): Boolean = nowMillis - mark.atMillis < UNAVAILABLE_TTL_MILLIS

    fun build(
        items: List<Item>,
        storeId: String,
        storesById: Map<String, Store>,
        currentTripId: String?,
        nowMillis: Long,
    ): StoreListView {
        val toBuy = mutableListOf<StoreListRow>()
        val inCart = mutableListOf<StoreListRow>()
        val notHere = mutableListOf<StoreListRow>()
        for (item in items) {
            val inThisCart = currentTripId != null && item.inCart.containsKey(currentTripId)
            // An item already in this trip's cart stays visible even if it no longer "needs" buying.
            val appearance =
                ListRules.appearance(item, storeId, storesById)
                    ?: when {
                        inThisCart -> Appearance(manual = true, stockTriggered = false, urgency = Urgency.NORMAL)
                        else -> continue
                    }
            val recentMarks = item.unavailableAt.filterValues { isRecent(it, nowMillis) }
            val row =
                StoreListRow(
                    item = item,
                    appearance = appearance,
                    otherCarts = item.inCart.values.filter { it.tripId != currentTripId },
                    unavailableElsewhere = recentMarks - storeId,
                )
            when {
                inThisCart -> inCart += row
                storeId in recentMarks -> notHere += row
                else -> toBuy += row
            }
        }
        val walkOrder = storesById[storeId]?.walkOrder.orEmpty()
        val byName = compareBy<StoreListRow> { NameKey.of(it.item.name) }
        val toBuyOrder =
            compareBy<StoreListRow>(
                // Items someone else already has in their cart sink to the end.
                { it.otherCarts.isNotEmpty() },
                // Items without a learned position come first, so they get noticed (and placed).
                { it.item.id in walkOrder },
                { walkOrder[it.item.id] },
            ).then(byName)
        return StoreListView(toBuy.sortedWith(toBuyOrder), inCart.sortedWith(byName), notHere.sortedWith(byName))
    }
}

/** Learns a store's walking order from the order items go into carts. */
object WalkOrder {
    /** Weight of the newest trip in the moving average. */
    const val NEWEST_TRIP_WEIGHT: Double = 0.3

    private const val SINGLE_ITEM_POSITION = 0.5

    /**
     * Folds one trip into [current]. [tripSequence] is item ids in the order they went into the cart; each gets
     * position index / (n - 1). Items seen for the first time take their position as is.
     */
    fun update(current: Map<String, Double>, tripSequence: List<String>): Map<String, Double> {
        val distinct = tripSequence.distinct()
        if (distinct.isEmpty()) return current
        val last = distinct.size - 1
        val result = current.toMutableMap()
        distinct.forEachIndexed { index, itemId ->
            val position = if (last == 0) SINGLE_ITEM_POSITION else index.toDouble() / last
            val previous = current[itemId]
            result[itemId] =
                if (previous == null) {
                    position
                } else {
                    previous + NEWEST_TRIP_WEIGHT * (position - previous)
                }
        }
        return result
    }
}
