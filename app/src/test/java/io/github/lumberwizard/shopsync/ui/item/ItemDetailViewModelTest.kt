package io.github.lumberwizard.shopsync.ui.item

import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ListSchema
import io.github.lumberwizard.shopsync.testing.FakeListRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import io.github.lumberwizard.shopsync.testing.addItem
import io.github.lumberwizard.shopsync.testing.addStore
import io.github.lumberwizard.shopsync.testing.testScope
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ItemDetailViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeListRepository()
    private val supermarket = repository.addStore("Supermarket")
    private val pharmacy = repository.addStore("Pharmacy", sortOrder = 1)
    private val milk = repository.addItem("Milk", setOf(supermarket))

    @Test
    fun `saving writes the edits and closes`() {
        val viewModel = ItemDetailViewModel(repository, testScope, milk)
        assertEquals(
            "Milk",
            viewModel.state.value.form
                ?.name,
        )
        viewModel.updateForm { it.copy(name = "Oat milk", unit = "L", defaultQty = "2", note = "") }
        viewModel.toggleStore(supermarket)
        viewModel.toggleStore(pharmacy)
        viewModel.save()
        val item = ListSchema.item(milk, checkNotNull(repository.doc(HouseholdCollections.ITEMS, milk)))
        assertEquals("Oat milk", item.name)
        assertEquals("L", item.unit)
        assertEquals(2.0, item.defaultQty)
        assertEquals(listOf(pharmacy), item.storeRules.map { it.storeId })
        assertTrue(viewModel.state.value.closed)
    }

    @Test
    fun `deleting removes the item`() {
        val viewModel = ItemDetailViewModel(repository, testScope, milk)
        viewModel.requestDelete(true)
        assertTrue(viewModel.state.value.confirmDelete)
        viewModel.delete()
        assertNull(repository.doc(HouseholdCollections.ITEMS, milk))
        assertTrue(viewModel.state.value.closed)
    }

    @Test
    fun `removing from the list keeps the item`() {
        val viewModel = ItemDetailViewModel(repository, testScope, milk)
        viewModel.removeFromList()
        assertNull(
            viewModel.state.value.item
                ?.need,
        )
        assertEquals(
            "Milk",
            viewModel.state.value.item
                ?.name,
        )
    }
}
