package io.github.lumberwizard.shopsync.ui.storelist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Need
import io.github.lumberwizard.shopsync.ui.common.BackTopBar
import io.github.lumberwizard.shopsync.ui.common.EmptyText
import io.github.lumberwizard.shopsync.ui.common.LoadingBox
import io.github.lumberwizard.shopsync.ui.common.formatQty
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@Composable
fun StoreListRoute(
    scope: ListScope,
    storeId: String?,
    actions: StoreListActions,
    modifier: Modifier = Modifier,
    viewModel: StoreListViewModel =
        hiltViewModel<StoreListViewModel, StoreListViewModel.Factory> { it.create(scope, storeId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val events =
        remember(viewModel) {
            StoreListEvents(
                onCheckOff = viewModel::checkOff,
                onRemove = viewModel::removeFromList,
                onQuickAdd = viewModel::quickAdd,
                onUndo = viewModel::undo,
                onUndoDismiss = viewModel::dismissUndo,
            )
        }
    StoreListScreen(state = state, actions = actions, events = events, modifier = modifier)
}

/** One store's shopping list. Tapping an item checks it off as bought, with Undo. */
@Composable
fun StoreListScreen(
    state: StoreListUiState,
    actions: StoreListActions,
    events: StoreListEvents,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    UndoSnackbar(offer = state.undo, host = snackbar, events = events)
    Scaffold(
        modifier = modifier,
        topBar = {
            BackTopBar(
                title = state.storeName ?: stringResource(R.string.home_all_items),
                onBack = actions.onBack,
                content = {
                    IconButton(onClick = actions.onAdd) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add_item))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val content = Modifier.padding(padding)
        when {
            !state.loaded -> LoadingBox(content)
            state.missing -> EmptyText(stringResource(R.string.store_list_missing), content)
            else -> StoreListContent(state = state, actions = actions, events = events, modifier = content)
        }
    }
}

@Composable
private fun UndoSnackbar(offer: UndoOffer?, host: SnackbarHostState, events: StoreListEvents) {
    val message =
        offer?.let {
            val text = if (it.kind == UndoOffer.Kind.BOUGHT) R.string.bought_item else R.string.removed_item
            stringResource(text, it.itemName)
        }
    val undoLabel = stringResource(R.string.action_undo)
    LaunchedEffect(offer?.serial) {
        if (offer == null || message == null) return@LaunchedEffect
        val result = host.showSnackbar(message = message, actionLabel = undoLabel, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) events.onUndo() else events.onUndoDismiss(offer.serial)
    }
}

@Composable
private fun StoreListContent(
    state: StoreListUiState,
    actions: StoreListActions,
    events: StoreListEvents,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        QuickAdd(onAdd = events.onQuickAdd, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (state.rows.isEmpty()) {
            EmptyText(stringResource(R.string.store_list_empty))
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(state.rows, key = { it.id }) { item ->
                    ItemRow(
                        item = item,
                        onCheckOff = { events.onCheckOff(item.id) },
                        onEdit = { actions.onOpenItem(item.id) },
                        onRemove = { events.onRemove(item.id) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun QuickAdd(onAdd: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) {
            onAdd(text)
            text = ""
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.quick_add_label)) },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        trailingIcon = {
            IconButton(onClick = submit, enabled = text.isNotBlank()) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add))
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemRow(
    item: Item,
    onCheckOff: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val note = item.note
    val qty = item.need?.qty
    Box(modifier = modifier) {
        ListItem(
            headlineContent = { Text(item.name) },
            modifier = Modifier.combinedClickable(onClick = onCheckOff, onLongClick = { menu = true }),
            supportingContent = if (note != null) ({ Text(note) }) else null,
            trailingContent =
                if (qty != null) ({ Text(formatQty(qty), style = MaterialTheme.typography.titleMedium) }) else null,
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_edit_item)) },
                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                onClick = {
                    menu = false
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_remove_from_list)) },
                onClick = {
                    menu = false
                    onRemove()
                },
            )
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun StoreListScreenPreview() {
    val rows =
        listOf(
            Item("m", "Milk", need = Need(qty = 2.0)),
            Item("b", "Bread", note = "Whole wheat", need = Need()),
        )
    ShopSyncTheme(dynamicColor = false) {
        StoreListScreen(
            state = StoreListUiState(loaded = true, storeName = "Supermarket", rows = rows),
            actions = StoreListActions({}, {}, {}),
            events = StoreListEvents({}, {}, {}, {}, {}),
        )
    }
}
