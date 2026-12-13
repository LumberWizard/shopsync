package io.github.lumberwizard.shopsync.domain.model

/** A place to buy things: either a generic category ("supermarket") or a specific store ("Shufersal Deal"). */
data class Store(
    val id: String,
    val name: String,
    val kind: Kind,
    /** For a [Kind.STORE]: ids of categories this store also covers. Ignored for categories. */
    val includes: Set<String> = emptySet(),
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    /** Learned walking order: item id → position in a trip, 0 (first) to 1 (last). */
    val walkOrder: Map<String, Double> = emptyMap(),
    /** When something was last bought here; Home shows recently used stores first. */
    val lastUsedAtMillis: Long? = null,
    /** The starter category this was added as (see StarterStores), if any. */
    val starter: String? = null,
) {
    enum class Kind { CATEGORY, STORE }
}

/**
 * Where an item is bought. With [stockThreshold] null this is a normal place to buy it (used for manual adds).
 * With a threshold, the item also appears here automatically once tracked stock is at or below it.
 */
data class StoreRule(
    val storeId: String,
    val stockThreshold: Double? = null,
)

data class Stock(
    val mode: Mode,
    /** For [Mode.LEVEL] this is on the 0..3 scale of [Level]. */
    val amount: Double,
    val unit: String? = null,
    val step: Double = 1.0,
) {
    enum class Mode { COUNT, LEVEL }

    /** Coarse stock levels, mapped onto one numeric scale so thresholds work the same for both modes. */
    enum class Level(
        val value: Double,
    ) {
        OUT(0.0),
        LOW(1.0),
        HALF(2.0),
        FULL(3.0),
        ;

        companion object {
            fun nearest(amount: Double): Level = entries.minBy { kotlin.math.abs(it.value - amount) }
        }
    }
}

/** The item is on the household list. */
data class Need(
    val qty: Double? = null,
    /** If set, this particular addition only applies to these stores. */
    val onlyStores: Set<String>? = null,
    val addedBy: String? = null,
    val addedAtMillis: Long = 0,
)

/** Mirror of an entry in an active trip's cart, stored on the item so every list can show it cheaply. */
data class CartMark(
    val tripId: String,
    val storeId: String,
    val by: String,
    val qty: Double? = null,
    val atMillis: Long = 0,
)

/** Someone found the item out of stock at a store. */
data class UnavailableMark(
    val by: String,
    val atMillis: Long,
)

data class Item(
    val id: String,
    val name: String,
    val storeRules: List<StoreRule> = emptyList(),
    val unit: String? = null,
    val defaultQty: Double? = null,
    val note: String? = null,
    /** Null when stock isn't tracked. */
    val stock: Stock? = null,
    /** Null when not manually added to the list. */
    val need: Need? = null,
    val inCart: Map<String, CartMark> = emptyMap(),
    /** Store id → when it was found out of stock there. */
    val unavailableAt: Map<String, UnavailableMark> = emptyMap(),
    val purchaseCount: Int = 0,
    val lastBoughtAtMillis: Long? = null,
    val lastBoughtStore: String? = null,
)
