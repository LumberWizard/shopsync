package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.model.Item
import kotlin.test.Test
import kotlin.test.assertEquals

class ItemSearchTest {
    @Test fun `normalizes case, spacing, accents, niqqud and Hebrew final letters`() {
        assertEquals("creme brulee", NameKey.of("  Crème   Brûlée "))
        assertEquals("לחמ", NameKey.of("לֶחֶם"))
        assertEquals(NameKey.of("חלב"), NameKey.of("חָלָב"))
    }

    @Test fun `ranks exact, then prefix, then word prefix, then by purchase count`() {
        val items =
            listOf(
                Item("1", "Tomato paste", purchaseCount = 1),
                Item("2", "Cherry tomatoes", purchaseCount = 9),
                Item("3", "Tomatoes", purchaseCount = 2),
                Item("4", "Tomato", purchaseCount = 0),
                Item("5", "Potatoes", purchaseCount = 50),
            )
        assertEquals(listOf("4", "3", "1", "2"), ItemSearch.search(items, "tomato").map { it.id })
    }

    @Test fun `finds existing item regardless of formatting so stores are remembered`() {
        val items = listOf(Item("1", "Laundry Detergent"))
        assertEquals("1", ItemSearch.findExact(items, " laundry  detergent")?.id)
    }

    @Test fun `Hebrew prefix matches word with final letter`() {
        val items = listOf(Item("1", "לחם מלא"))
        assertEquals(listOf("1"), ItemSearch.search(items, "לחם").map { it.id })
        assertEquals(listOf("1"), ItemSearch.search(items, "מל").map { it.id })
    }
}
