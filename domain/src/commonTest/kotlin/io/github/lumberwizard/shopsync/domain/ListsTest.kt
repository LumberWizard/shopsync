package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Need
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.model.StoreRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ListsTest {
    private val supermarket = Store("sup", "Supermarket", Store.Kind.CATEGORY, sortOrder = 0)
    private val pharmacy = Store("pha", "Pharmacy", Store.Kind.CATEGORY, sortOrder = 1)
    private val shufersal =
        Store("shu", "Shufersal", Store.Kind.STORE, includes = setOf("sup"), sortOrder = 2, lastUsedAtMillis = 5)
    private val old = Store("old", "Closed", Store.Kind.CATEGORY, archived = true)
    private val stores = listOf(supermarket, pharmacy, shufersal, old)

    private val milk = Item("milk", "Milk", listOf(StoreRule("sup")), need = Need(), purchaseCount = 9)
    private val bread = Item("bread", "Bread", listOf(StoreRule("sup")), need = Need())
    private val soap = Item("soap", "Soap", listOf(StoreRule("pha")))
    private val catalog = listOf(milk, bread, soap)

    @Test fun tilesCountEachStoresListRecentlyUsedFirstAndSkipArchived() {
        val tiles = StoreTiles.build(stores, catalog)
        assertEquals(listOf("shu", "sup", "pha"), tiles.map { it.store.id })
        assertEquals(listOf(2, 2, 0), tiles.map { it.count })
    }

    @Test fun allNeededListsItemsOnTheListByName() {
        assertEquals(listOf("Bread", "Milk"), StoreTiles.allNeeded(catalog).map { it.name })
    }

    @Test fun starterSetSkipsWhatsAlreadyThere() {
        assertEquals(
            listOf("greengrocer", "bakery", "hardware"),
            StarterStores.missing(listOf("supermarket", null, "pharmacy")),
        )
    }

    @Test fun importMatchesTheCatalogAndKeepsKnownStores() {
        val rows = ItemDrafts.importRows("2 milk\nsoap\nbananas", catalog, defaultStoreIds = setOf("shu"))
        assertEquals(listOf("milk", "soap", "bananas"), rows.map { it.entry.name })
        assertEquals(listOf(milk, soap, null), rows.map { it.match })
        assertEquals(listOf(setOf("sup"), setOf("pha"), setOf("shu")), rows.map { it.storeIds })
        assertEquals(2.0, ItemDrafts.draft(rows[0]).qty)
    }

    @Test fun suggestedStoresAreTheMostUsed() {
        assertEquals(listOf("sup", "pha"), ItemDrafts.suggestedStores(catalog, stores, limit = 2).map { it.id })
    }

    @Test fun importOfNothingIsEmpty() {
        assertNull(ItemDrafts.importRows("  \n", catalog, emptySet()).firstOrNull())
    }
}
