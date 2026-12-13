package io.github.lumberwizard.shopsync.domain.schema

import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Need
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.model.StoreRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ListSchemaTest {
    /** What a write turns into once stored: field ops applied to [before]. */
    private fun apply(before: Map<String, Any?>, fields: Fields): Map<String, Any?> {
        val after = before.toMutableMap()
        for ((key, value) in fields) {
            when (value) {
                FieldOp.Delete -> after.remove(key)
                is FieldOp.Increment -> after[key] = ((after[key] as? Number)?.toLong() ?: 0) + value.by
                else -> after[key] = value
            }
        }
        return after
    }

    @Test fun aNewStoreReadsBack() {
        val data = StoreWrites.newStore(StoreDraft(" Shufersal ", Store.Kind.STORE, setOf("b", "a")), 3, 100)
        assertEquals(
            Store("s", "Shufersal", Store.Kind.STORE, includes = setOf("a", "b"), sortOrder = 3),
            ListSchema.store("s", data),
        )
    }

    @Test fun aCategoryNeverCoversOthers() {
        val data = StoreWrites.editStore("Pharmacy", Store.Kind.CATEGORY, setOf("x"))
        assertEquals(emptyList<String>(), data[StoreFields.INCLUDES])
    }

    @Test fun aNewItemIsOnTheList() {
        val data = ItemWrites.newItem(ItemDraft("חָלָב ", setOf("sup"), qty = 2.0, note = " 3% "), "u1", 50)
        val item = ListSchema.item("i", data)
        assertEquals("חָלָב", item.name)
        assertEquals(setOf("name", "storeRules", "note", "need", "purchaseCount", "createdAt"), data.keys)
        assertEquals(listOf(StoreRule("sup")), item.storeRules)
        assertEquals(Need(qty = 2.0, addedBy = "u1", addedAtMillis = 50), item.need)
        assertEquals("3%", item.note)
        assertEquals(0, item.purchaseCount)
    }

    @Test fun reAddingRemembersNewStoresButNotOneOffs() {
        val milk = Item("m", "Milk", listOf(StoreRule("sup", 1.0)))
        val usual = ItemWrites.addToList(milk, ItemDraft("Milk", setOf("sup", "shu")), "u", 1)
        assertEquals(
            listOf(StoreRule("sup", 1.0), StoreRule("shu")),
            ListSchema.item("m", apply(mapOf("name" to "Milk"), usual)).storeRules,
        )
        val oneOff = ItemWrites.addToList(milk, ItemDraft("Milk", setOf("shu"), onlyThisTime = true), "u", 1)
        assertNull(oneOff[ItemFields.STORE_RULES])
        assertEquals(setOf("shu"), ListSchema.item("m", apply(emptyMap(), oneOff)).need?.onlyStores)
    }

    @Test fun editingKeepsThresholdsOfKeptStores() {
        val milk = Item("m", "Milk", listOf(StoreRule("sup", 1.0), StoreRule("old")), unit = "l")
        val data =
            ItemWrites.editItem(
                milk,
                ItemEdit("Milk 3%", listOf("sup", "shu"), unit = " ", defaultQty = 2.0, note = null),
            )
        val item = ListSchema.item("m", apply(mapOf("unit" to "l", "note" to "x"), data))
        assertEquals(listOf(StoreRule("sup", 1.0), StoreRule("shu")), item.storeRules)
        assertNull(item.unit)
        assertNull(item.note)
        assertEquals(2.0, item.defaultQty)
    }

    @Test fun checkOffAndUndoRestoreTheItemExactly() {
        val before =
            ItemWrites.newItem(ItemDraft("Milk", setOf("sup"), qty = 2.0), "u1", 10) +
                mapOf(ItemFields.PURCHASE_COUNT to 4L)
        val item = ListSchema.item("m", before)
        val change = ItemWrites.checkOff(item, "shu", 99)

        val bought = ListSchema.item("m", apply(before, change.update))
        assertNull(bought.need)
        assertEquals(5, bought.purchaseCount)
        assertEquals(99L, bought.lastBoughtAtMillis)
        assertEquals("shu", bought.lastBoughtStore)

        val undone = ListSchema.item("m", apply(apply(before, change.update), change.undo))
        assertEquals(item, undone)
    }

    @Test fun checkOffWithoutAStoreKeepsTheLastStore() {
        val before =
            ItemWrites.newItem(ItemDraft("Milk", setOf("sup")), "u1", 10) +
                mapOf(ItemFields.LAST_BOUGHT_STORE to "sup")
        val change = ItemWrites.checkOff(ListSchema.item("m", before), null, 99)
        val bought = apply(before, change.update)
        assertEquals("sup", ListSchema.item("m", bought).lastBoughtStore)
        assertEquals(ListSchema.item("m", before), ListSchema.item("m", apply(bought, change.undo)))
    }

    @Test fun removeFromListAndUndo() {
        val before = ItemWrites.newItem(ItemDraft("Milk", setOf("sup")), "u1", 10)
        val change = ItemWrites.removeFromList(ListSchema.item("m", before))
        assertNull(ListSchema.item("m", apply(before, change.update)).need)
        assertEquals(
            ListSchema.item("m", before),
            ListSchema.item("m", apply(apply(before, change.update), change.undo)),
        )
    }

    @Test fun malformedFieldsGetDefaults() {
        val item =
            ListSchema.item(
                "x",
                mapOf("name" to 3, "storeRules" to listOf("bad", mapOf("storeId" to "a")), "need" to "no"),
            )
        assertEquals("", item.name)
        assertEquals(listOf(StoreRule("a")), item.storeRules)
        assertNull(item.need)
        assertEquals(Store.Kind.CATEGORY, ListSchema.store("s", mapOf("kind" to "SHOP")).kind)
    }
}
