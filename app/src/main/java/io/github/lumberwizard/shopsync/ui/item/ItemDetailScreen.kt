package io.github.lumberwizard.shopsync.ui.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Need
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.model.StoreRule
import io.github.lumberwizard.shopsync.ui.common.BackTopBar
import io.github.lumberwizard.shopsync.ui.common.EmptyText
import io.github.lumberwizard.shopsync.ui.common.LoadingBox
import io.github.lumberwizard.shopsync.ui.common.StoreChips
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@Composable
fun ItemDetailRoute(
    scope: ListScope,
    itemId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ItemDetailViewModel =
        hiltViewModel<ItemDetailViewModel, ItemDetailViewModel.Factory> { it.create(scope, itemId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val events =
        remember(viewModel) {
            ItemDetailEvents(
                onFormChange = viewModel::updateForm,
                onToggleStore = viewModel::toggleStore,
                onSave = viewModel::save,
                onRemoveFromList = viewModel::removeFromList,
                onRequestDelete = viewModel::requestDelete,
                onDelete = viewModel::delete,
            )
        }
    val close by rememberUpdatedState(onBack)
    LaunchedEffect(state.closed) { if (state.closed) close() }
    ItemDetailScreen(state = state, events = events, onBack = onBack, modifier = modifier)
}

/** Edit an item: its name, unit, usual stores, usual quantity and note. */
@Composable
fun ItemDetailScreen(
    state: ItemDetailUiState,
    events: ItemDetailEvents,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val form = state.form
    Scaffold(
        modifier = modifier,
        topBar = {
            BackTopBar(
                title = state.item?.name ?: stringResource(R.string.item_name_label),
                onBack = onBack,
                content = {
                    if (state.item != null) {
                        IconButton(onClick = { events.onRequestDelete(true) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                },
            )
        },
    ) { padding ->
        val content = Modifier.padding(padding)
        when {
            !state.loaded -> LoadingBox(content)
            form == null || state.item == null -> EmptyText(stringResource(R.string.item_missing), content)
            else -> ItemFields(state.item, form, state.stores, events, content)
        }
    }
    val item = state.item
    if (state.confirmDelete && item != null) {
        AlertDialog(
            onDismissRequest = { events.onRequestDelete(false) },
            confirmButton = {
                TextButton(onClick = events.onDelete) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { events.onRequestDelete(false) }) { Text(stringResource(R.string.action_cancel)) }
            },
            title = { Text(stringResource(R.string.delete_item_title, item.name)) },
            text = { Text(stringResource(R.string.delete_item_body)) },
        )
    }
}

@Composable
private fun ItemFields(
    item: Item,
    form: ItemForm,
    stores: List<Store>,
    events: ItemDetailEvents,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Field(form.name, stringResource(R.string.item_name_label), { v -> events.onFormChange { it.copy(name = v) } })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(
                value = form.defaultQty,
                label = stringResource(R.string.default_qty_label),
                onValueChange = { v -> events.onFormChange { it.copy(defaultQty = v.take(QTY_LENGTH)) } },
                modifier = Modifier.weight(1f),
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Field(
                value = form.unit,
                label = stringResource(R.string.unit_label),
                onValueChange = { v -> events.onFormChange { it.copy(unit = v) } },
                modifier = Modifier.weight(1f),
            )
        }
        Field(form.note, stringResource(R.string.note_label), { v -> events.onFormChange { it.copy(note = v) } })
        Text(stringResource(R.string.stores_title), style = MaterialTheme.typography.titleSmall)
        StoreChips(stores = stores, selected = form.storeIds.toSet(), onToggle = events.onToggleStore)
        if (item.need != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.item_on_list), modifier = Modifier.weight(1f))
                OutlinedButton(onClick = events.onRemoveFromList) {
                    Text(stringResource(R.string.action_remove_from_list))
                }
            }
        }
        Button(onClick = events.onSave, enabled = form.name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_save))
        }
    }
}

@Composable
private fun Field(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = keyboard,
    )
}

private const val QTY_LENGTH = 8

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun ItemDetailScreenPreview() {
    val item = Item("m", "Milk", listOf(StoreRule("s")), unit = "L", need = Need())
    ShopSyncTheme(dynamicColor = false) {
        ItemDetailScreen(
            state =
                ItemDetailUiState(
                    loaded = true,
                    item = item,
                    form = ItemForm.of(item),
                    stores = listOf(Store("s", "Supermarket", Store.Kind.CATEGORY)),
                ),
            events = ItemDetailEvents({}, {}, {}, {}, {}, {}),
            onBack = {},
        )
    }
}
