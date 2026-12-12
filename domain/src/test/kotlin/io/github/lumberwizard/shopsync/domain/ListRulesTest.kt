package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.model.CartMark
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Need
import io.github.lumberwizard.shopsync.domain.model.Stock
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.model.StoreRule
import io.github.lumberwizard.shopsync.domain.model.UnavailableMark
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListRulesTest {
    private val supermarket = Store("supermarket", "Supermarket", Store.Kind.CATEGORY)
    private val wholesale = Store("wholesale", "Wholesale", Store.Kind.CATEGORY)
    private val butcher = Store("butcher", "Butcher", Store.Kind.CATEGORY)
    private val shufersal = Store("shufersal", "Shufersal", Store.Kind.STORE, includes = setOf("supermarket"))
    private val stores = listOf(supermarket, wholesale, butcher, shufersal).associateBy { it.id }

    private fun detergent(amount: Double, need: Need? = null) =
        Item(
            id = "det",
            name = "Laundry detergent",
            storeRules = listOf(StoreRule("wholesale", 2.0), StoreRule("supermarket", 0.5)),
            stock = Stock(Stock.Mode.COUNT, amount, unit = "bottles"),
            need = need,
        )

    @Test fun `manual item appears at each of its stores and not elsewhere`() {
        val milk = Item("milk", "Milk", listOf(StoreRule("supermarket")), need = Need())
        assertNotNull(ListRules.appearance(milk, "supermarket", stores))
        assertNull(ListRules.appearance(milk, "butcher", stores))
    }

    @Test fun `specific store shows items of the categories it covers`() {
        val milk = Item("milk", "Milk", listOf(StoreRule("supermarket")), need = Need())
        assertNotNull(ListRules.appearance(milk, "shufersal", stores))
    }

    @Test fun `category does not show items tagged only with a specific store`() {
        val hummus = Item("h", "Hummus", listOf(StoreRule("shufersal")), need = Need())
        assertNull(ListRules.appearance(hummus, "supermarket", stores))
        assertNotNull(ListRules.appearance(hummus, "shufersal", stores))
    }

    @Test fun `onlyStores limits a single addition`() {
        val meat =
            Item(
                "m",
                "Ground beef",
                listOf(StoreRule("butcher"), StoreRule("supermarket")),
                need = Need(onlyStores = setOf("butcher")),
            )
        assertNotNull(ListRules.appearance(meat, "butcher", stores))
        assertNull(ListRules.appearance(meat, "supermarket", stores))
    }

    @Test fun `plenty of stock and no manual need - nowhere`() {
        val item = detergent(3.0)
        assertNull(ListRules.appearance(item, "wholesale", stores))
        assertNull(ListRules.appearance(item, "supermarket", stores))
        assertFalse(ListRules.isNeeded(item))
    }

    @Test fun `low stock - only the wholesale list`() {
        val item = detergent(2.0)
        val atWholesale = assertNotNull(ListRules.appearance(item, "wholesale", stores))
        assertTrue(atWholesale.stockTriggered)
        assertFalse(atWholesale.manual)
        assertEquals(Urgency.LOW, atWholesale.urgency)
        assertNull(ListRules.appearance(item, "supermarket", stores))
        assertTrue(ListRules.isNeeded(item))
    }

    @Test fun `nearly out - both lists, urgent, including via a store that covers supermarket`() {
        val item = detergent(0.0)
        assertEquals(Urgency.URGENT, ListRules.appearance(item, "wholesale", stores)?.urgency)
        assertEquals(Urgency.URGENT, ListRules.appearance(item, "supermarket", stores)?.urgency)
        assertNotNull(ListRules.appearance(item, "shufersal", stores))
    }

    @Test fun `manual add of a stock item shows at all its stores`() {
        val item = detergent(3.0, need = Need())
        assertNotNull(ListRules.appearance(item, "wholesale", stores))
        assertNotNull(ListRules.appearance(item, "supermarket", stores))
    }

    @Test fun `level mode uses the same scale`() {
        val oil =
            Item(
                "oil",
                "Olive oil",
                listOf(StoreRule("supermarket", Stock.Level.LOW.value)),
                stock = Stock(Stock.Mode.LEVEL, Stock.Level.LOW.value),
            )
        assertNotNull(ListRules.appearance(oil, "supermarket", stores))
        val halfFull = oil.copy(stock = oil.stock!!.copy(amount = Stock.Level.HALF.value))
        assertNull(ListRules.appearance(halfFull, "supermarket", stores))
        assertEquals(Stock.Level.HALF, Stock.Level.nearest(1.8))
    }

    @Test fun `store list splits cart, follows walk order and sinks items in other carts`() {
        val eggs = Item("eggs", "Eggs", listOf(StoreRule("supermarket")), need = Need())
        val bread =
            Item(
                "bread",
                "Bread",
                listOf(StoreRule("supermarket")),
                need = Need(),
                inCart = mapOf("t2" to CartMark("t2", "wholesale", "dana")),
            )
        val apples = Item("apples", "Apples", listOf(StoreRule("supermarket")), need = Need())
        val unplaced = Item("salt", "Salt", listOf(StoreRule("supermarket")), need = Need())
        val inMyCart =
            Item(
                "rice",
                "Rice",
                listOf(StoreRule("supermarket")),
                need = Need(),
                inCart = mapOf("t1" to CartMark("t1", "shufersal", "me")),
            )
        val walkOrder = mapOf("eggs" to 0.2, "apples" to 0.7, "bread" to 0.1, "det" to 0.9)
        val walked = stores + ("shufersal" to shufersal.copy(walkOrder = walkOrder))
        val view =
            StoreListBuilder.build(
                listOf(eggs, bread, apples, unplaced, inMyCart, detergent(0.0)),
                "shufersal",
                walked,
                currentTripId = "t1",
                nowMillis = NOW,
            )
        assertEquals(listOf("salt", "eggs", "apples", "det", "bread"), view.toBuy.map { it.item.id })
        assertEquals(
            listOf("dana"),
            view.toBuy
                .last()
                .otherCarts
                .map { it.by },
        )
        assertEquals(listOf("rice"), view.inCart.map { it.item.id })
    }

    @Test fun `item stays in cart section even after it stops being needed`() {
        val restocked = detergent(5.0).copy(inCart = mapOf("t1" to CartMark("t1", "wholesale", "me")))
        val view = StoreListBuilder.build(listOf(restocked), "wholesale", stores, currentTripId = "t1", nowMillis = NOW)
        assertEquals(listOf("det"), view.inCart.map { it.item.id })
    }

    @Test fun `out of stock mark moves item to not-here, shows elsewhere, and lapses after 48 hours`() {
        val hourAgo = UnavailableMark("dana", NOW - HOUR)
        val milk =
            Item(
                "milk",
                "Milk",
                listOf(StoreRule("supermarket")),
                need = Need(),
                unavailableAt = mapOf("shufersal" to hourAgo),
            )
        val atShufersal = StoreListBuilder.build(listOf(milk), "shufersal", stores, null, NOW)
        assertEquals(listOf("milk"), atShufersal.notHere.map { it.item.id })
        assertTrue(atShufersal.toBuy.isEmpty())

        val atSupermarket = StoreListBuilder.build(listOf(milk), "supermarket", stores, null, NOW)
        assertEquals(
            setOf("shufersal"),
            atSupermarket.toBuy
                .single()
                .unavailableElsewhere.keys,
        )

        val later = NOW + StoreListBuilder.UNAVAILABLE_TTL_MILLIS
        val twoDaysOn = StoreListBuilder.build(listOf(milk), "shufersal", stores, null, later)
        assertEquals(listOf("milk"), twoDaysOn.toBuy.map { it.item.id })
        assertTrue(
            twoDaysOn.toBuy
                .single()
                .unavailableElsewhere
                .isEmpty(),
        )
    }

    @Test fun `walk order takes first position as is, then moves 30 percent towards each new trip`() {
        val first = WalkOrder.update(emptyMap(), listOf("a", "b", "c"))
        assertEquals(mapOf("a" to 0.0, "b" to 0.5, "c" to 1.0), first)
        val second = WalkOrder.update(first, listOf("c", "a", "a", "d"))
        assertEquals(0.7, second.getValue("c"), DELTA)
        assertEquals(0.15, second.getValue("a"), DELTA)
        assertEquals(1.0, second.getValue("d"), DELTA)
        assertEquals(0.5, second.getValue("b"), DELTA)
        assertEquals(mapOf("x" to 0.5), WalkOrder.update(emptyMap(), listOf("x")))
        assertEquals(first, WalkOrder.update(first, emptyList()))
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val HOUR = 60L * 60 * 1000
        const val DELTA = 1e-9
    }
}
