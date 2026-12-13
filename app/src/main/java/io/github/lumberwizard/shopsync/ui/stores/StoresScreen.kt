package io.github.lumberwizard.shopsync.ui.stores

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.domain.StarterStores
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.ui.common.BackTopBar
import io.github.lumberwizard.shopsync.ui.common.LoadingBox
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@Composable
fun StoresRoute(
    scope: ListScope,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StoresViewModel =
        hiltViewModel<StoresViewModel, StoresViewModel.Factory> { it.create(scope) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val events =
        remember(viewModel) {
            StoresEvents(
                onEdit = viewModel::edit,
                onEditorChange = viewModel::updateEditor,
                onEditorSave = viewModel::saveEditor,
                onEditorClose = viewModel::closeEditor,
                onArchive = viewModel::setArchived,
                onMove = viewModel::move,
                onAddStarters = viewModel::addStarters,
            )
        }
    StoresScreen(state = state, events = events, onBack = onBack, modifier = modifier)
}

/** The household's stores and categories, in the order Home and pickers show them. */
@Composable
fun StoresScreen(state: StoresUiState, events: StoresEvents, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { BackTopBar(title = stringResource(R.string.stores_title), onBack = onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { events.onEdit(null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.action_new_store)) },
            )
        },
    ) { padding ->
        if (state.loaded) {
            StoreLists(state = state, events = events, modifier = Modifier.padding(padding))
        } else {
            LoadingBox(Modifier.padding(padding))
        }
    }
    state.editor?.let { StoreEditorDialog(editor = it, categories = state.categories, events = events) }
}

@Composable
private fun StoreLists(state: StoresUiState, events: StoresEvents, modifier: Modifier = Modifier) {
    val starterNames = StarterStores.KEYS.associateWith { stringResource(starterName(it)) }
    val storeNames = state.stores.associate { it.id to it.name }
    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        if (state.stores.isEmpty() && state.missingStarters.isNotEmpty()) {
            item(key = "starters") {
                StarterCard(
                    names = state.missingStarters.mapNotNull { starterNames[it] },
                    onAdd = { events.onAddStarters(starterNames) },
                )
            }
        } else if (state.stores.isEmpty()) {
            item(key = "empty") { Text(stringResource(R.string.stores_empty_body), modifier = Modifier.padding(16.dp)) }
        }
        itemsIndexed(state.stores, key = { _, store -> store.id }) { index, store ->
            StoreRow(
                store = store,
                covers = store.includes.mapNotNull { storeNames[it] },
                canMoveUp = index > 0,
                canMoveDown = index < state.stores.lastIndex,
                events = events,
            )
        }
        archived(state.archived, events)
    }
}

private fun LazyListScope.archived(stores: List<Store>, events: StoresEvents) {
    if (stores.isEmpty()) return
    item(key = "archived") {
        Text(
            stringResource(R.string.archived_header),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 8.dp),
        )
    }
    itemsIndexed(stores, key = { _, store -> "archived-" + store.id }) { _, store ->
        ListItem(
            headlineContent = { Text(store.name) },
            trailingContent = {
                TextButton(onClick = { events.onArchive(store.id, false) }) {
                    Text(stringResource(R.string.action_restore))
                }
            },
        )
    }
}

@Composable
private fun StarterCard(names: List<String>, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.starter_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.starter_body, names.joinToString()))
            Button(onClick = onAdd) { Text(stringResource(R.string.action_add_starters)) }
        }
    }
}

@Composable
private fun StoreRow(
    store: Store,
    covers: List<String>,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    events: StoresEvents,
    modifier: Modifier = Modifier,
) {
    val kind =
        when {
            store.kind == Store.Kind.CATEGORY -> stringResource(R.string.kind_category)
            covers.isEmpty() -> stringResource(R.string.kind_store)
            else -> stringResource(R.string.store_covers_list, covers.joinToString())
        }
    ListItem(
        headlineContent = { Text(store.name) },
        modifier = modifier.clickable { events.onEdit(store.id) },
        supportingContent = { Text(kind) },
        trailingContent = {
            Row {
                IconButton(onClick = { events.onMove(store.id, -1) }, enabled = canMoveUp) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.action_move_up))
                }
                IconButton(onClick = { events.onMove(store.id, 1) }, enabled = canMoveDown) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.action_move_down))
                }
            }
        },
    )
}

/** The name of a starter category in the user's language. */
private fun starterName(key: String): Int =
    when (key) {
        "supermarket" -> R.string.starter_supermarket
        "greengrocer" -> R.string.starter_greengrocer
        "pharmacy" -> R.string.starter_pharmacy
        "bakery" -> R.string.starter_bakery
        else -> R.string.starter_hardware
    }

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun StoresScreenPreview() {
    val stores =
        listOf(
            Store("s", "Supermarket", Store.Kind.CATEGORY),
            Store("p", "Pharmacy", Store.Kind.CATEGORY, sortOrder = 1),
            Store("d", "Shufersal Deal", Store.Kind.STORE, includes = setOf("s", "p"), sortOrder = 2),
        )
    ShopSyncTheme(dynamicColor = false) {
        StoresScreen(
            state =
                StoresUiState(
                    loaded = true,
                    stores = stores,
                    archived = listOf(Store("b", "Bakery", Store.Kind.CATEGORY)),
                ),
            events = StoresEvents({}, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}),
            onBack = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun StoresScreenEmptyPreview() {
    ShopSyncTheme(dynamicColor = false) {
        StoresScreen(
            state = StoresUiState(loaded = true, missingStarters = StarterStores.KEYS),
            events = StoresEvents({}, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}),
            onBack = {},
        )
    }
}
