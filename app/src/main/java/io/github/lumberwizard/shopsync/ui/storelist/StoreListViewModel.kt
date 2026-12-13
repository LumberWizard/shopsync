package io.github.lumberwizard.shopsync.ui.storelist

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
import io.github.lumberwizard.shopsync.data.Undoable
import io.github.lumberwizard.shopsync.data.data
import io.github.lumberwizard.shopsync.domain.StoreListBuilder
import io.github.lumberwizard.shopsync.domain.StoreTiles
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.schema.ItemDraft
import io.github.lumberwizard.shopsync.domain.schema.ListLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** What the snackbar offers to undo. [serial] tells two offers for the same item apart. */
data class UndoOffer(
    val kind: Kind,
    val itemName: String,
    val serial: Int,
    val undoable: Undoable,
) {
    enum class Kind { BOUGHT, REMOVED }
}

data class StoreListUiState(
    val loaded: Boolean = false,
    /** The store's name; null for the list of everything. */
    val storeName: String? = null,
    /** The store was deleted or archived while open. */
    val missing: Boolean = false,
    val rows: List<Item> = emptyList(),
    val undo: UndoOffer? = null,
)

/** Where a store list leads. */
data class StoreListActions(
    val onBack: () -> Unit,
    val onAdd: () -> Unit,
    val onOpenItem: (String) -> Unit,
)

/** Row actions, sent to the ViewModel. */
data class StoreListEvents(
    val onCheckOff: (String) -> Unit,
    val onRemove: (String) -> Unit,
    val onQuickAdd: (String) -> Unit,
    val onUndo: () -> Unit,
    val onUndoDismiss: (Int) -> Unit,
)

/** One store's list, or with no [storeId] everything on the household list. Tapping a row checks it off. */
@HiltViewModel(assistedFactory = StoreListViewModel.Factory::class)
class StoreListViewModel
    @AssistedInject
    constructor(
        private val repository: ListRepository,
        private val clock: Clock,
        @Assisted private val scope: ListScope,
        @Assisted private val storeId: String?,
    ) : ViewModel() {
        private val data =
            repository.data(scope.householdId).stateIn(viewModelScope, SharingStarted.Eagerly, ListData())
        private val undo = MutableStateFlow<UndoOffer?>(null)
        private var serial = 0

        val state: StateFlow<StoreListUiState> =
            combine(data, undo) { data, undo -> build(data, undo) }
                .stateIn(viewModelScope, SharingStarted.Eagerly, StoreListUiState())

        private fun build(data: ListData, undo: UndoOffer?): StoreListUiState {
            if (storeId == null) {
                return StoreListUiState(data.loaded, rows = StoreTiles.allNeeded(data.items), undo = undo)
            }
            val storesById = data.stores.associateBy { it.id }
            val store = storesById[storeId]?.takeUnless { it.archived }
            val view = StoreListBuilder.build(data.items, storeId, storesById, null, clock.nowMillis())
            return StoreListUiState(
                loaded = data.loaded,
                storeName = store?.name,
                missing = data.loaded && store == null,
                rows = (view.toBuy + view.notHere).map { it.item },
                undo = undo,
            )
        }

        fun checkOff(itemId: String) {
            val item = find(itemId) ?: return
            offer(UndoOffer.Kind.BOUGHT, item, ListDocWrites.checkOff(item, storeId, clock.nowMillis()))
        }

        fun removeFromList(itemId: String) {
            val item = find(itemId) ?: return
            offer(UndoOffer.Kind.REMOVED, item, ListDocWrites.removeFromList(item))
        }

        fun undo() {
            val offer = undo.value ?: return
            undo.value = null
            repository.write(scope.householdId, offer.undoable.undo)
        }

        /** The snackbar went away without Undo. */
        fun dismissUndo(serial: Int) {
            undo.update { if (it?.serial == serial) null else it }
        }

        /** Adds [name] to this list straight away. */
        fun quickAdd(name: String) {
            val trimmed = name.trim().take(ListLimits.ITEM_NAME)
            if (trimmed.isEmpty()) return
            val draft = ItemDraft(trimmed, setOfNotNull(storeId))
            repository.write(
                scope.householdId,
                listOf(ListDocWrites.add(data.value.items, draft, scope, clock.nowMillis())),
            )
        }

        private fun offer(kind: UndoOffer.Kind, item: Item, undoable: Undoable) {
            repository.write(scope.householdId, undoable.writes)
            undo.value = UndoOffer(kind, item.name, ++serial, undoable)
        }

        private fun find(itemId: String): Item? = data.value.items.find { it.id == itemId }

        @AssistedFactory
        interface Factory {
            fun create(scope: ListScope, storeId: String?): StoreListViewModel
        }
    }
