package io.github.lumberwizard.shopsync.ui.importing

import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ListSchema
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

class ImportViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeListRepository()
    private val supermarket = repository.addStore("Supermarket")
    private val greengrocer = repository.addStore("Greengrocer", sortOrder = 1)

    @Test
    fun `shared text goes straight to the preview, matched against the catalog`() {
        repository.addItem("חלב", setOf(supermarket), onList = false)
        val text =
            """
            חלב x2
            עגבניות
            3 מלפפונים
            """.trimIndent()
        val viewModel = ImportViewModel(repository, testClock, testScope, greengrocer, text)
        val rows = checkNotNull(viewModel.state.value.rows)
        assertEquals(listOf("חלב", "עגבניות", "מלפפונים"), rows.map { it.edit.name })
        assertEquals(listOf(true, false, false), rows.map { it.known })
        assertEquals(setOf(supermarket), rows[0].edit.storeIds)
        assertEquals(setOf(greengrocer), rows[1].edit.storeIds)
        assertEquals(3.0, rows[2].edit.qty)
    }

    @Test
    fun `unticked rows are left out and everything goes in one batch`() {
        val viewModel = ImportViewModel(repository, testClock, testScope, null, "")
        assertNull(viewModel.state.value.rows)
        viewModel.onTextChange("eggs, flour, sugar")
        viewModel.preview()
        viewModel.updateRow(1) { it.copy(included = false) }
        viewModel.updateRow(2) { it.copy(name = "Brown sugar", storeIds = setOf(supermarket)) }
        assertEquals(2, viewModel.state.value.includedCount)
        viewModel.add()

        assertEquals(1, repository.batches.size)
        val items =
            repository.ids(HouseholdCollections.ITEMS).map {
                ListSchema.item(it, checkNotNull(repository.doc(HouseholdCollections.ITEMS, it)))
            }
        assertEquals(setOf("eggs", "Brown sugar"), items.map { it.name }.toSet())
        assertEquals(listOf(supermarket), items.single { it.name == "Brown sugar" }.storeRules.map { it.storeId })
        assertEquals(2, viewModel.state.value.addedCount)
    }
}
