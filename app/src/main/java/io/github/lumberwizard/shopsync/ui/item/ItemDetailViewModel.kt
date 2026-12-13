package io.github.lumberwizard.shopsync.ui.item

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.lumberwizard.shopsync.data.DocWrite
import io.github.lumberwizard.shopsync.data.ListData
import io.github.lumberwizard.shopsync.data.ListDocWrites
import io.github.lumberwizard.shopsync.data.ListRepository
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.data.data
import io.github.lumberwizard.shopsync.domain.StoreTiles
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ItemEdit
import io.github.lumberwizard.shopsync.domain.schema.ItemWrites
import io.github.lumberwizard.shopsync.domain.schema.ListLimits
import io.github.lumberwizard.shopsync.ui.additem.parseQty
import io.github.lumberwizard.shopsync.ui.common.formatQty
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class ItemForm(
    val name: String,
    val unit: String,
    val defaultQty: String,
    val note: String,
    val storeIds: List<String>,
) {
    companion object {
        fun of(item: Item): ItemForm =
            ItemForm(
                name = item.name,
                unit = item.unit.orEmpty(),
                defaultQty = item.defaultQty?.let(::formatQty).orEmpty(),
                note = item.note.orEmpty(),
                storeIds = item.storeRules.map { it.storeId },
            )
    }
}

data class ItemDetailUiState(
    val loaded: Boolean = false,
    val item: Item? = null,
    /** Null until the item has loaded. */
    val form: ItemForm? = null,
    val stores: List<Store> = emptyList(),
    val confirmDelete: Boolean = false,
    /** Saved or deleted: the screen closes. */
    val closed: Boolean = false,
) {
    val canSave: Boolean get() = form != null && form.name.isNotBlank()
}

data class ItemDetailEvents(
    val onFormChange: ((ItemForm) -> ItemForm) -> Unit,
    val onToggleStore: (String) -> Unit,
    val onSave: () -> Unit,
    val onRemoveFromList: () -> Unit,
    val onRequestDelete: (Boolean) -> Unit,
    val onDelete: () -> Unit,
)

/** One catalog item: its name, unit, usual stores, default quantity and note. */
@HiltViewModel(assistedFactory = ItemDetailViewModel.Factory::class)
class ItemDetailViewModel
    @AssistedInject
    constructor(
        private val repository: ListRepository,
        @Assisted private val scope: ListScope,
        @Assisted private val itemId: String,
    ) : ViewModel() {
        private val data =
            repository.data(scope.householdId).stateIn(viewModelScope, SharingStarted.Eagerly, ListData())
        private val form = MutableStateFlow<ItemForm?>(null)
        private val confirmDelete = MutableStateFlow(false)
        private val closed = MutableStateFlow(false)

        val state: StateFlow<ItemDetailUiState> =
            combine(data, form, confirmDelete, closed) { data, form, confirm, closed ->
                val item = data.items.find { it.id == itemId }
                ItemDetailUiState(
                    loaded = data.loaded,
                    item = item,
                    form = form ?: item?.let(ItemForm::of),
                    stores = choices(data.stores, item),
                    confirmDelete = confirm,
                    closed = closed,
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, ItemDetailUiState())

        fun updateForm(transform: (ItemForm) -> ItemForm) {
            val current = state.value.form ?: return
            form.value =
                transform(current).let {
                    it.copy(
                        name = it.name.take(ListLimits.ITEM_NAME),
                        unit = it.unit.take(ListLimits.UNIT),
                        note = it.note.take(ListLimits.NOTE),
                    )
                }
        }

        fun toggleStore(id: String) {
            updateForm { it.copy(storeIds = if (id in it.storeIds) it.storeIds - id else it.storeIds + id) }
        }

        fun save() {
            val current = state.value
            val item = current.item ?: return
            val edit = current.form?.takeIf { current.canSave } ?: return
            val fields =
                ItemWrites.editItem(
                    item,
                    ItemEdit(edit.name, edit.storeIds, edit.unit, parseQty(edit.defaultQty), edit.note),
                )
            write(DocWrite.Update(HouseholdCollections.ITEMS, item.id, fields))
        }

        fun removeFromList() {
            val item = state.value.item ?: return
            repository.write(scope.householdId, ListDocWrites.removeFromList(item).writes)
        }

        fun requestDelete(show: Boolean) {
            confirmDelete.value = show
        }

        fun delete() {
            confirmDelete.value = false
            write(DocWrite.Delete(HouseholdCollections.ITEMS, itemId))
        }

        private fun write(write: DocWrite) {
            repository.write(scope.householdId, listOf(write))
            closed.value = true
        }

        @AssistedFactory
        interface Factory {
            fun create(scope: ListScope, itemId: String): ItemDetailViewModel
        }
    }

/** Active stores, then archived ones the item still uses, so they can be taken off. */
internal fun choices(stores: List<Store>, item: Item?): List<Store> {
    val used =
        item
            ?.storeRules
            ?.map { it.storeId }
            .orEmpty()
            .toSet()
    return StoreTiles.ordered(stores) + stores.filter { it.archived && it.id in used }
}
