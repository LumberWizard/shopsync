package io.github.lumberwizard.shopsync.ui.importing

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
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.ItemDraft
import io.github.lumberwizard.shopsync.domain.schema.ListLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One entry of the preview, as the user left it. */
data class ImportRowEdit(
    val name: String,
    val qty: Double?,
    val storeIds: Set<String>,
    val included: Boolean = true,
)

data class ImportRowUi(
    val edit: ImportRowEdit,
    /** Already in the catalog: it goes back on the list rather than being created. */
    val known: Boolean,
)

data class ImportUiState(
    val text: String = "",
    /** Null while the text is being edited; the parsed entries once previewed. */
    val rows: List<ImportRowUi>? = null,
    val stores: List<Store> = emptyList(),
    /** How many items were added; the screen closes once set. */
    val addedCount: Int? = null,
) {
    val includedCount: Int get() = rows.orEmpty().count { it.edit.included }
}

data class ImportEvents(
    val onTextChange: (String) -> Unit,
    val onPreview: () -> Unit,
    val onEditText: () -> Unit,
    val onRowChange: (Int, (ImportRowEdit) -> ImportRowEdit) -> Unit,
    val onAdd: () -> Unit,
)

/** Paste or share a list, check the preview, add everything in one batch. */
@HiltViewModel(assistedFactory = ImportViewModel.Factory::class)
class ImportViewModel
    @AssistedInject
    constructor(
        private val repository: ListRepository,
        private val clock: Clock,
        @Assisted private val scope: ListScope,
        @Assisted("store") private val storeId: String?,
        @Assisted("text") initialText: String,
    ) : ViewModel() {
        private val data =
            repository.data(scope.householdId).stateIn(viewModelScope, SharingStarted.Eagerly, ListData())
        private val text = MutableStateFlow(initialText)
        private val rows = MutableStateFlow<List<ImportRowEdit>?>(null)
        private val addedCount = MutableStateFlow<Int?>(null)

        val state: StateFlow<ImportUiState> =
            combine(data, text, rows, addedCount) { data, text, rows, added ->
                ImportUiState(
                    text = text,
                    rows = rows?.map { ImportRowUi(it, ItemSearch.findExact(data.items, it.name) != null) },
                    stores = StoreTiles.ordered(data.stores),
                    addedCount = added,
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, ImportUiState(text = initialText))

        init {
            // Shared text goes straight to the preview, once the catalog is there to match against.
            if (initialText.isNotBlank()) {
                viewModelScope.launch {
                    data.first { it.loaded }
                    preview()
                }
            }
        }

        fun onTextChange(value: String) {
            text.value = value
        }

        fun preview() {
            val known = data.value
            val defaults = setOfNotNull(storeId?.takeIf { id -> known.stores.any { it.id == id } })
            rows.value =
                ItemDrafts.importRows(text.value, known.items, defaults).map {
                    ImportRowEdit(it.entry.name, it.entry.qty, it.storeIds)
                }
        }

        /** Back to editing the text. */
        fun editText() {
            rows.value = null
        }

        fun updateRow(index: Int, transform: (ImportRowEdit) -> ImportRowEdit) {
            rows.update { current ->
                current?.mapIndexed { i, row ->
                    if (i == index) transform(row).let { it.copy(name = it.name.take(ListLimits.ITEM_NAME)) } else row
                }
            }
        }

        fun add() {
            val chosen = rows.value.orEmpty().filter { it.included && it.name.isNotBlank() }
            if (chosen.isEmpty()) return
            val now = clock.nowMillis()
            val catalog = data.value.items
            val writes =
                chosen.map { row ->
                    ListDocWrites.add(catalog, ItemDraft(row.name.trim(), row.storeIds, row.qty), scope, now)
                }
            repository.write(scope.householdId, writes)
            addedCount.value = chosen.size
        }

        @AssistedFactory
        interface Factory {
            fun create(
                scope: ListScope,
                @Assisted("store") storeId: String?,
                @Assisted("text") initialText: String,
            ): ImportViewModel
        }
    }
