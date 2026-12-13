package io.github.lumberwizard.shopsync.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.lumberwizard.shopsync.data.ListRepository
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.data.data
import io.github.lumberwizard.shopsync.domain.StoreTile
import io.github.lumberwizard.shopsync.domain.StoreTiles
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val loaded: Boolean = false,
    val tiles: List<StoreTile> = emptyList(),
    /** How many items are on the list at any store. */
    val allCount: Int = 0,
    /** Stores and items this device can't open yet (sealed with a key it hasn't received). */
    val unreadable: Int = 0,
)

/** Where Home leads. */
data class HomeActions(
    val onOpenStore: (String) -> Unit,
    val onOpenAll: () -> Unit,
    val onAdd: () -> Unit,
    val onOpenStores: () -> Unit,
    val onOpenHousehold: () -> Unit,
)

@HiltViewModel(assistedFactory = HomeViewModel.Factory::class)
class HomeViewModel
    @AssistedInject
    constructor(
        repository: ListRepository,
        @Assisted scope: ListScope,
    ) : ViewModel() {
        val state: StateFlow<HomeUiState> =
            repository
                .data(scope.householdId)
                .map { data ->
                    HomeUiState(
                        loaded = data.loaded,
                        tiles = StoreTiles.build(data.stores, data.items),
                        allCount = StoreTiles.allNeeded(data.items).size,
                        unreadable = data.unreadable,
                    )
                }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())

        @AssistedFactory
        interface Factory {
            fun create(scope: ListScope): HomeViewModel
        }
    }
