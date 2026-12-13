package io.github.lumberwizard.shopsync.ui.additem

import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ItemFields
import io.github.lumberwizard.shopsync.domain.schema.ListSchema
import io.github.lumberwizard.shopsync.domain.schema.NeedFields
import io.github.lumberwizard.shopsync.testing.FakeListRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import io.github.lumberwizard.shopsync.testing.addItem
import io.github.lumberwizard.shopsync.testing.addStore
import io.github.lumberwizard.shopsync.testing.testClock
import io.github.lumberwizard.shopsync.testing.testScope
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AddItemViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeListRepository()
    private val supermarket = repository.addStore("Supermarket")
    private val pharmacy = repository.addStore("Pharmacy", sortOrder = 1)

    private fun item(id: String) = ListSchema.item(id, checkNotNull(repository.doc(HouseholdCollections.ITEMS, id)))

    @Test
    fun `a new item starts at the store the screen was opened from`() {
        val viewModel = AddItemViewModel(repository, testClock, testScope, pharmacy)
        viewModel.onNameChange("Plasters")
        assertNull(viewModel.state.value.match)
        assertEquals(setOf(pharmacy), viewModel.state.value.selectedStoreIds)

        viewModel.toggleStore(supermarket)
        viewModel.updateForm { it.copy(qty = "2", note = "waterproof") }
        viewModel.add()

        val created = item(repository.ids(HouseholdCollections.ITEMS).single())
        assertEquals("Plasters", created.name)
        assertEquals(setOf(supermarket, pharmacy), created.storeRules.map { it.storeId }.toSet())
        assertEquals(2.0, created.need?.qty)
        assertEquals("waterproof", created.note)
        assertEquals("Plasters", viewModel.state.value.added)
        assertEquals("", viewModel.state.value.form.name)
    }

    @Test
    fun `a known name selects its usual stores and adds it back`() {
        val milk = repository.addItem("Milk", setOf(supermarket), onList = false)
        val viewModel = AddItemViewModel(repository, testClock, testScope, null)
        viewModel.onNameChange("milk")
        assertEquals(
            milk,
            viewModel.state.value.match
                ?.id,
        )
        assertEquals(setOf(supermarket), viewModel.state.value.selectedStoreIds)
        viewModel.add()
        assertEquals(1, repository.ids(HouseholdCollections.ITEMS).size)
        assertEquals("me", item(milk).need?.addedBy)
    }

    @Test
    fun `only this time lists it elsewhere without changing its usual stores`() {
        val milk = repository.addItem("Milk", setOf(supermarket), onList = false)
        val viewModel = AddItemViewModel(repository, testClock, testScope, null)
        viewModel.onNameChange("Milk")
        viewModel.toggleStore(supermarket)
        viewModel.toggleStore(pharmacy)
        viewModel.updateForm { it.copy(onlyThisTime = true) }
        viewModel.add()
        assertEquals(listOf(supermarket), item(milk).storeRules.map { it.storeId })
        assertEquals(setOf(pharmacy), item(milk).need?.onlyStores)
    }

    @Test
    fun `suggestions add in one tap at their usual stores`() {
        val milk = repository.addItem("Milk", setOf(supermarket), onList = false)
        repository.addItem("Mint", setOf(supermarket), onList = false)
        val viewModel = AddItemViewModel(repository, testClock, testScope, pharmacy)
        viewModel.onNameChange("Mi")
        assertEquals(
            setOf("Milk", "Mint"),
            viewModel.state.value.suggestions
                .map { it.name }
                .toSet(),
        )
        viewModel.addSuggestion(milk)
        val need = repository.doc(HouseholdCollections.ITEMS, milk)?.get(ItemFields.NEED) as Map<*, *>
        assertNull(need[NeedFields.ONLY_STORES])
        assertEquals(listOf(supermarket), item(milk).storeRules.map { it.storeId })
    }

    @Test
    fun `quantities accept a decimal comma and ignore nonsense`() {
        assertEquals(1.5, parseQty("1,5"))
        assertEquals(2.0, parseQty(" 2 "))
        assertNull(parseQty("two"))
        assertNull(parseQty("0"))
    }
}
