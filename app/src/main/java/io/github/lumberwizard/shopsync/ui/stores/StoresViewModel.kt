package io.github.lumberwizard.shopsync.ui.stores

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.lumberwizard.shopsync.data.Clock
import io.github.lumberwizard.shopsync.data.DocWrite
import io.github.lumberwizard.shopsync.data.ListData
import io.github.lumberwizard.shopsync.data.ListRepository
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.data.data
import io.github.lumberwizard.shopsync.domain.NameKey
import io.github.lumberwizard.shopsync.domain.StarterStores
import io.github.lumberwizard.shopsync.domain.StoreTiles
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ListLimits
import io.github.lumberwizard.shopsync.domain.schema.StoreDraft
import io.github.lumberwizard.shopsync.domain.schema.StoreWrites
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** The store being created ([id] null) or edited. */
data class StoreEditor(
    val id: String? = null,
    val name: String = "",
    val kind: Store.Kind = Store.Kind.CATEGORY,
    val includes: Set<String> = emptySet(),
) {
    val canSave: Boolean get() = name.isNotBlank()
}

data class StoresUiState(
    val loaded: Boolean = false,
    /** Active stores in the household's order. */
    val stores: List<Store> = emptyList(),
    val archived: List<Store> = emptyList(),
    /** Starter categories not added yet; offered while the household has no stores. */
    val missingStarters: List<String> = emptyList(),
    val editor: StoreEditor? = null,
) {
    /** Categories a store can cover, apart from the one being edited. */
    val categories: List<Store> get() = stores.filter { it.kind == Store.Kind.CATEGORY && it.id != editor?.id }
}

private const val STORES = HouseholdCollections.STORES

data class StoresEvents(
    val onEdit: (String?) -> Unit,
    val onEditorChange: ((StoreEditor) -> StoreEditor) -> Unit,
    val onEditorSave: () -> Unit,
    val onEditorClose: () -> Unit,
    val onArchive: (String, Boolean) -> Unit,
    val onMove: (String, Int) -> Unit,
    val onAddStarters: (Map<String, String>) -> Unit,
)

/** Create, rename, reorder and archive stores and categories. */
@HiltViewModel(assistedFactory = StoresViewModel.Factory::class)
class StoresViewModel
    @AssistedInject
    constructor(
        private val repository: ListRepository,
        private val clock: Clock,
        @Assisted private val scope: ListScope,
    ) : ViewModel() {
        private val data =
            repository.data(scope.householdId).stateIn(viewModelScope, SharingStarted.Eagerly, ListData())
        private val editor = MutableStateFlow<StoreEditor?>(null)

        val state: StateFlow<StoresUiState> =
            combine(data, editor) { data, editor ->
                StoresUiState(
                    loaded = data.loaded,
                    stores = StoreTiles.ordered(data.stores),
                    archived = data.stores.filter { it.archived }.sortedBy { NameKey.of(it.name) },
                    missingStarters = StarterStores.missing(data.stores.map { it.starter }),
                    editor = editor,
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, StoresUiState())

        /** Opens the editor: for a new store with no [storeId]. */
        fun edit(storeId: String?) {
            val store = data.value.stores.find { it.id == storeId }
            editor.value = store?.let { StoreEditor(it.id, it.name, it.kind, it.includes) } ?: StoreEditor()
        }

        fun updateEditor(transform: (StoreEditor) -> StoreEditor) {
            editor.value = editor.value?.let(transform)?.let { it.copy(name = it.name.take(ListLimits.STORE_NAME)) }
        }

        fun closeEditor() {
            editor.value = null
        }

        fun saveEditor() {
            val current = editor.value?.takeIf { it.canSave } ?: return
            val write =
                if (current.id == null) {
                    val draft = StoreDraft(current.name, current.kind, current.includes)
                    DocWrite.Create(STORES, StoreWrites.newStore(draft, nextSortOrder(), clock.nowMillis()))
                } else {
                    val fields = StoreWrites.editStore(current.name, current.kind, current.includes)
                    DocWrite.Update(STORES, current.id, fields)
                }
            repository.write(scope.householdId, listOf(write))
            editor.value = null
        }

        fun setArchived(storeId: String, archived: Boolean) {
            // A restored store goes to the end, so it doesn't jump in front of the ones in use.
            val fields =
                StoreWrites.archiveStore(archived) +
                    if (archived) emptyMap() else StoreWrites.sortOrder(nextSortOrder())
            repository.write(scope.householdId, listOf(DocWrite.Update(STORES, storeId, fields)))
            if (editor.value?.id == storeId) editor.value = null
        }

        /** Moves a store up ([by] -1) or down (+1) in the household's order. */
        fun move(storeId: String, by: Int) {
            val order = state.value.stores.toMutableList()
            val from = order.indexOfFirst { it.id == storeId }
            val to = from + by
            if (from < 0 || to !in order.indices) return
            order.add(to, order.removeAt(from))
            val writes =
                order.mapIndexedNotNull { index, store ->
                    DocWrite.Update(STORES, store.id, StoreWrites.sortOrder(index)).takeIf { store.sortOrder != index }
                }
            repository.write(scope.householdId, writes)
        }

        /** Adds the starter categories not added yet; [names] gives each key's name in the user's language. */
        fun addStarters(names: Map<String, String>) {
            val now = clock.nowMillis()
            val first = nextSortOrder()
            val writes =
                state.value.missingStarters.mapIndexedNotNull { index, key ->
                    names[key]?.let { name ->
                        val draft = StoreDraft(name, Store.Kind.CATEGORY, starter = key)
                        DocWrite.Create(STORES, StoreWrites.newStore(draft, first + index, now))
                    }
                }
            repository.write(scope.householdId, writes)
        }

        private fun nextSortOrder(): Int = (data.value.stores.maxOfOrNull { it.sortOrder } ?: -1) + 1

        @AssistedFactory
        interface Factory {
            fun create(scope: ListScope): StoresViewModel
        }
    }
