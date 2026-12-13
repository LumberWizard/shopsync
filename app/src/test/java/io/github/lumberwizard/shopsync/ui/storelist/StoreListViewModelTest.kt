package io.github.lumberwizard.shopsync.ui.storelist

import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ItemFields
import io.github.lumberwizard.shopsync.domain.schema.StoreFields
import io.github.lumberwizard.shopsync.testing.FakeListRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import io.github.lumberwizard.shopsync.testing.NOW
import io.github.lumberwizard.shopsync.testing.addItem
import io.github.lumberwizard.shopsync.testing.addStore
import io.github.lumberwizard.shopsync.testing.testClock
import io.github.lumberwizard.shopsync.testing.testScope
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoreListViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeListRepository()
    private val supermarket = repository.addStore("Supermarket")
    private val pharmacy = repository.addStore("Pharmacy", sortOrder = 1)

    private fun viewModel(storeId: String? = supermarket) =
        StoreListViewModel(repository, testClock, testScope, storeId)

    private fun names(viewModel: StoreListViewModel) =
        viewModel.state.value.rows
            .map { it.name }

    @Test
    fun `shows only what is on this store's list, by name`() {
        repository.addItem("Milk", setOf(supermarket))
        repository.addItem("Bread", setOf(supermarket))
        repository.addItem("Aspirin", setOf(pharmacy))
        repository.addItem("Rice", setOf(supermarket), onList = false)
        val viewModel = viewModel()
        assertEquals("Supermarket", viewModel.state.value.storeName)
        assertEquals(listOf("Bread", "Milk"), names(viewModel))
    }

    @Test
    fun `checking off counts a purchase and undo puts it back`() {
        val milk = repository.addItem("Milk", setOf(supermarket))
        val viewModel = viewModel()

        viewModel.checkOff(milk)
        assertEquals(emptyList(), names(viewModel))
        val bought = checkNotNull(repository.doc(HouseholdCollections.ITEMS, milk))
        assertEquals(1L, bought[ItemFields.PURCHASE_COUNT])
        assertEquals(supermarket, bought[ItemFields.LAST_BOUGHT_STORE])
        assertEquals(NOW, repository.doc(HouseholdCollections.STORES, supermarket)?.get(StoreFields.LAST_USED_AT))
        assertEquals(
            UndoOffer.Kind.BOUGHT,
            viewModel.state.value.undo
                ?.kind,
        )

        viewModel.undo()
        assertEquals(listOf("Milk"), names(viewModel))
        assertEquals(0L, repository.doc(HouseholdCollections.ITEMS, milk)?.get(ItemFields.PURCHASE_COUNT))
        assertNull(viewModel.state.value.undo)
    }

    @Test
    fun `removing does not count a purchase`() {
        val milk = repository.addItem("Milk", setOf(supermarket))
        val viewModel = viewModel()
        viewModel.removeFromList(milk)
        assertEquals(emptyList(), names(viewModel))
        assertEquals(0, repository.doc(HouseholdCollections.ITEMS, milk)?.get(ItemFields.PURCHASE_COUNT))
        viewModel.undo()
        assertEquals(listOf("Milk"), names(viewModel))
    }

    @Test
    fun `a dismissed snackbar only clears its own offer`() {
        val milk = repository.addItem("Milk", setOf(supermarket))
        val bread = repository.addItem("Bread", setOf(supermarket))
        val viewModel = viewModel()
        viewModel.checkOff(milk)
        val first = checkNotNull(viewModel.state.value.undo).serial
        viewModel.checkOff(bread)
        viewModel.dismissUndo(first)
        assertEquals(
            "Bread",
            viewModel.state.value.undo
                ?.itemName,
        )
    }

    @Test
    fun `quick add creates a new item here, or re-adds a known one`() {
        val rice = repository.addItem("Rice", setOf(pharmacy), onList = false)
        val viewModel = viewModel()
        viewModel.quickAdd("  Eggs ")
        viewModel.quickAdd("rice")
        assertEquals(listOf("Eggs", "Rice"), names(viewModel))
        // Rice is now also bought at the supermarket.
        assertEquals(2, (repository.doc(HouseholdCollections.ITEMS, rice)?.get(ItemFields.STORE_RULES) as List<*>).size)
    }

    @Test
    fun `everything lists items from every store and checks off without a store`() {
        repository.addItem("Milk", setOf(supermarket))
        val aspirin = repository.addItem("Aspirin", setOf(pharmacy))
        val viewModel = viewModel(storeId = null)
        assertNull(viewModel.state.value.storeName)
        assertEquals(listOf("Aspirin", "Milk"), names(viewModel))
        viewModel.checkOff(aspirin)
        assertNull(repository.doc(HouseholdCollections.ITEMS, aspirin)?.get(ItemFields.LAST_BOUGHT_STORE))
        assertEquals(1, repository.batches.last().size)
    }

    @Test
    fun `an archived store shows as missing`() {
        val viewModel = viewModel(storeId = "gone")
        assertTrue(viewModel.state.value.missing)
    }
}
