package io.github.lumberwizard.shopsync.ui.stores

import io.github.lumberwizard.shopsync.domain.StarterStores
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.testing.FakeListRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import io.github.lumberwizard.shopsync.testing.addStore
import io.github.lumberwizard.shopsync.testing.testClock
import io.github.lumberwizard.shopsync.testing.testScope
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StoresViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeListRepository()

    private fun viewModel() = StoresViewModel(repository, testClock, testScope)

    @Test
    fun `the starter set adds every common category once, in order`() {
        val viewModel = viewModel()
        assertEquals(StarterStores.KEYS, viewModel.state.value.missingStarters)
        val names = StarterStores.KEYS.associateWith { it.uppercase() }
        viewModel.addStarters(names)
        assertEquals(
            StarterStores.KEYS.map { it.uppercase() },
            viewModel.state.value.stores
                .map { it.name },
        )
        assertEquals(emptyList(), viewModel.state.value.missingStarters)
        viewModel.addStarters(names)
        assertEquals(StarterStores.KEYS.size, viewModel.state.value.stores.size)
    }

    @Test
    fun `the editor creates a store that covers categories`() {
        val pharmacy = repository.addStore("Pharmacy")
        val viewModel = viewModel()
        viewModel.edit(null)
        viewModel.updateEditor { it.copy(name = " Deal ", kind = Store.Kind.STORE, includes = setOf(pharmacy)) }
        viewModel.saveEditor()
        assertNull(viewModel.state.value.editor)
        val deal =
            viewModel.state.value.stores
                .single { it.name == "Deal" }
        assertEquals(Store.Kind.STORE, deal.kind)
        assertEquals(setOf(pharmacy), deal.includes)
        assertEquals(1, deal.sortOrder)
    }

    @Test
    fun `moving rewrites the order`() {
        val a = repository.addStore("A", sortOrder = 0)
        repository.addStore("B", sortOrder = 1)
        val c = repository.addStore("C", sortOrder = 2)
        val viewModel = viewModel()
        viewModel.move(c, -1)
        assertEquals(
            listOf("A", "C", "B"),
            viewModel.state.value.stores
                .map { it.name },
        )
        viewModel.move(a, -1)
        assertEquals(
            listOf("A", "C", "B"),
            viewModel.state.value.stores
                .map { it.name },
        )
    }

    @Test
    fun `archived stores leave the list and come back at the end`() {
        val a = repository.addStore("A", sortOrder = 0)
        repository.addStore("B", sortOrder = 1)
        val viewModel = viewModel()
        viewModel.setArchived(a, true)
        assertEquals(
            listOf("B"),
            viewModel.state.value.stores
                .map { it.name },
        )
        assertEquals(
            listOf("A"),
            viewModel.state.value.archived
                .map { it.name },
        )
        viewModel.setArchived(a, false)
        assertEquals(
            listOf("B", "A"),
            viewModel.state.value.stores
                .map { it.name },
        )
    }
}
