package io.github.lumberwizard.shopsync.ui.additem

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.lumberwizard.shopsync.data.Clock
import io.github.lumberwizard.shopsync.data.ListData
import io.github.lumberwizard.shopsync.data.ListDocWrites
import io.github.lumberwizard.shopsync.data.ListRepository
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.data.data
import io.github.lumberwizard.shopsync.domain.ItemDrafts
import io.github.lumberwizard.shopsync.domain.ItemSearch
import io.github.lumberwizard.shopsync.domain.StoreTiles
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.ItemDraft
import io.github.lumberwizard.shopsync.domain.schema.ListLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** What the user typed. [storeIds] is null until they pick stores themselves. */
data class AddItemForm(
    val name: String = "",
    val storeIds: Set<String>? = null,
    val qty: String = "",
    val note: String = "",
    val onlyThisTime: Boolean = false,
)

data class AddItemUiState(
    val form: AddItemForm = AddItemForm(),
    /** Catalog items matching the name, best first. */
    val suggestions: List<Item> = emptyList(),
    /** The catalog item with exactly this name: adding puts it back on the list. */
    val match: Item? = null,
    /** Stores most items are bought at come first. */
    val stores: List<Store> = emptyList(),
    val selectedStoreIds: Set<String> = emptySet(),
    /** The name of what was just added, for a confirmation. */
    val added: String? = null,
) {
    val canAdd: Boolean get() = form.name.isNotBlank()
}

data class AddItemEvents(
    val onNameChange: (String) -> Unit,
    val onFormChange: ((AddItemForm) -> AddItemForm) -> Unit,
    val onToggleStore: (String) -> Unit,
    val onAdd: () -> Unit,
    val onAddSuggestion: (String) -> Unit,
)

/** Adds one item: a known item with its remembered stores, or a new one with stores to choose. */
@HiltViewModel(assistedFactory = AddItemViewModel.Factory::class)
class AddItemViewModel
    @AssistedInject
    constructor(
        private val repository: ListRepository,
        private val clock: Clock,
        @Assisted private val scope: ListScope,
        @Assisted private val storeId: String?,
    ) : ViewModel() {
        private val data =
            repository.data(scope.householdId).stateIn(viewModelScope, SharingStarted.Eagerly, ListData())
        private val form = MutableStateFlow(AddItemForm())
        private val added = MutableStateFlow<String?>(null)

        val state: StateFlow<AddItemUiState> =
            combine(data, form, added) { data, form, added -> build(data, form, added) }
                .stateIn(viewModelScope, SharingStarted.Eagerly, AddItemUiState())

        private fun build(data: ListData, form: AddItemForm, added: String?): AddItemUiState {
            val match = form.name.takeIf { it.isNotBlank() }?.let { ItemSearch.findExact(data.items, it) }
            val remembered = match?.storeRules?.map { it.storeId }?.toSet()
            val suggested = ItemDrafts.suggestedStores(data.items, data.stores).map { it.id }
            val stores =
                StoreTiles.ordered(data.stores).sortedBy { store ->
                    suggested.indexOf(store.id).takeIf { it >= 0 } ?: suggested.size
                }
            val fromList = setOfNotNull(storeId?.takeIf { id -> stores.any { it.id == id } })
            return AddItemUiState(
                form = form,
                suggestions = ItemSearch.search(data.items, form.name, SUGGESTIONS).filterNot { it == match },
                match = match,
                stores = stores,
                selectedStoreIds = form.storeIds ?: remembered ?: fromList,
                added = added,
            )
        }

        /** A new name forgets stores picked for the previous one. */
        fun onNameChange(name: String) {
            form.update { it.copy(name = name.take(ListLimits.ITEM_NAME), storeIds = null, onlyThisTime = false) }
            added.value = null
        }

        fun updateForm(transform: (AddItemForm) -> AddItemForm) {
            form.update(transform)
        }

        fun toggleStore(id: String) {
            val selected = state.value.selectedStoreIds
            form.update { it.copy(storeIds = if (id in selected) selected - id else selected + id) }
        }

        fun add() {
            val current = state.value
            if (!current.canAdd) return
            val name = current.form.name.trim()
            val draft =
                ItemDraft(
                    name = name,
                    storeIds = current.selectedStoreIds,
                    qty = parseQty(current.form.qty),
                    note = current.form.note,
                    onlyThisTime = current.match != null && current.form.onlyThisTime,
                )
            write(draft)
            form.value = AddItemForm()
            added.value = name
        }

        /** Puts a suggested catalog item back on the list in one tap, at its usual stores. */
        fun addSuggestion(itemId: String) {
            val item = data.value.items.find { it.id == itemId } ?: return
            write(ItemDraft(item.name, item.storeRules.map { it.storeId }.toSet()))
            form.value = AddItemForm()
            added.value = item.name
        }

        private fun write(draft: ItemDraft) {
            repository.write(
                scope.householdId,
                listOf(ListDocWrites.add(data.value.items, draft, scope, clock.nowMillis())),
            )
        }

        @AssistedFactory
        interface Factory {
            fun create(scope: ListScope, storeId: String?): AddItemViewModel
        }

        private companion object {
            const val SUGGESTIONS = 6
        }
    }

/** "2", "1.5" or "1,5"; anything else (or nothing) means no quantity. */
internal fun parseQty(text: String): Double? =
    text
        .trim()
        .replace(',', '.')
        .toDoubleOrNull()
        ?.takeIf { it > 0 }
