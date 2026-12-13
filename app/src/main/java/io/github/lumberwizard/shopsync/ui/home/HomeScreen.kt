package io.github.lumberwizard.shopsync.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.domain.StoreTile
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.ui.common.LoadingBox
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@Composable
fun HomeRoute(
    scope: ListScope,
    householdName: String,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    viewModel: HomeViewModel =
        hiltViewModel<HomeViewModel, HomeViewModel.Factory>(key = scope.householdId) { it.create(scope) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeScreen(householdName = householdName, state = state, actions = actions, modifier = modifier, locked = locked)
}

/**
 * The household's front page: a tile per store with how much is on its list. [locked]: this device doesn't have the
 * household's current key yet, so nothing can be shown or added.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    householdName: String,
    state: HomeUiState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(householdName) },
                actions = {
                    IconButton(onClick = actions.onOpenStores) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = stringResource(R.string.stores_title))
                    }
                    IconButton(onClick = actions.onOpenHousehold) {
                        Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.household_title))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = actions.onAdd,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.action_add_item)) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            val note =
                when {
                    locked -> R.string.household_locked
                    state.unreadable > 0 -> R.string.lists_unreadable
                    else -> null
                }
            note?.let {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            val content = Modifier.weight(1f)
            when {
                !state.loaded || locked -> LoadingBox(content)
                state.tiles.isEmpty() -> NoStores(onOpenStores = actions.onOpenStores, modifier = content)
                else -> Tiles(state = state, actions = actions, modifier = content)
            }
        }
    }
}

@Composable
private fun Tiles(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "all") {
            Tile(
                title = stringResource(R.string.home_all_items),
                count = state.allCount,
                onClick = actions.onOpenAll,
                highlighted = true,
            )
        }
        items(state.tiles, key = { it.store.id }) { tile ->
            Tile(title = tile.store.name, count = tile.count, onClick = { actions.onOpenStore(tile.store.id) })
        }
    }
}

@Composable
private fun Tile(
    title: String,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val colors =
        if (highlighted) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        }
    Card(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Text(
                text = stringResource(R.string.home_to_buy, count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoStores(onOpenStores: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.home_no_stores_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.home_no_stores_body),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onOpenStores) { Text(stringResource(R.string.action_set_up_stores)) }
    }
}

private val previewActions = HomeActions({}, {}, {}, {}, {})

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun HomeScreenPreview() {
    val tiles =
        listOf(
            StoreTile(Store("s", "Supermarket", Store.Kind.CATEGORY), 5),
            StoreTile(Store("p", "Pharmacy", Store.Kind.CATEGORY), 1),
        )
    ShopSyncTheme(dynamicColor = false) {
        HomeScreen("Cohen", HomeUiState(loaded = true, tiles = tiles, allCount = 6), previewActions)
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenEmptyPreview() {
    ShopSyncTheme(dynamicColor = false) { HomeScreen("Cohen", HomeUiState(loaded = true), previewActions) }
}
