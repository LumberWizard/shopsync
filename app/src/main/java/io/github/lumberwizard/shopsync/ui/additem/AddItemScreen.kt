package io.github.lumberwizard.shopsync.ui.additem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.ListLimits
import io.github.lumberwizard.shopsync.ui.common.BackTopBar
import io.github.lumberwizard.shopsync.ui.common.StoreChips
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@Composable
fun AddItemRoute(
    scope: ListScope,
    storeId: String?,
    onBack: () -> Unit,
    onPaste: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AddItemViewModel =
        hiltViewModel<AddItemViewModel, AddItemViewModel.Factory> { it.create(scope, storeId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val events =
        remember(viewModel) {
            AddItemEvents(
                onNameChange = viewModel::onNameChange,
                onFormChange = viewModel::updateForm,
                onToggleStore = viewModel::toggleStore,
                onAdd = viewModel::add,
                onAddSuggestion = viewModel::addSuggestion,
            )
        }
    AddItemScreen(state = state, events = events, onBack = onBack, onPaste = onPaste, modifier = modifier)
}

/** Type a name: pick a known item, or describe a new one and where it's bought. */
@Composable
fun AddItemScreen(
    state: AddItemUiState,
    events: AddItemEvents,
    onBack: () -> Unit,
    onPaste: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    val added = state.added?.let { stringResource(R.string.added_item, it) }
    LaunchedEffect(added) { if (added != null) snackbar.showSnackbar(added) }
    Scaffold(
        modifier = modifier,
        topBar = {
            BackTopBar(
                title = stringResource(R.string.action_add_item),
                onBack = onBack,
                content = { TextButton(onClick = onPaste) { Text(stringResource(R.string.action_paste_list)) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NameField(state = state, events = events)
            for (item in state.suggestions) {
                Suggestion(
                    item = item,
                    onPick = { events.onNameChange(item.name) },
                    onAdd = { events.onAddSuggestion(item.id) },
                )
            }
            if (state.form.name.isNotBlank()) Details(state = state, events = events)
        }
    }
}

@Composable
private fun NameField(state: AddItemUiState, events: AddItemEvents, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = state.form.name,
        onValueChange = events.onNameChange,
        modifier = modifier.fillMaxWidth().focusRequester(focus),
        label = { Text(stringResource(R.string.item_name_label)) },
        supportingText = if (state.match != null) ({ Text(stringResource(R.string.add_item_known)) }) else null,
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
    )
}

@Composable
private fun Suggestion(item: Item, onPick: () -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        headlineContent = { Text(item.name) },
        modifier = modifier.clickable(onClick = onPick),
        trailingContent = {
            IconButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add_to_list, item.name))
            }
        },
    )
}

@Composable
private fun Details(state: AddItemUiState, events: AddItemEvents, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.stores_title), style = MaterialTheme.typography.titleSmall)
        if (state.stores.isEmpty()) {
            Text(stringResource(R.string.no_stores_hint), style = MaterialTheme.typography.bodyMedium)
        } else {
            StoreChips(
                stores = state.stores,
                selected = state.selectedStoreIds,
                onToggle = events.onToggleStore,
            )
        }
        if (state.match != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.form.onlyThisTime,
                    onCheckedChange = { checked -> events.onFormChange { it.copy(onlyThisTime = checked) } },
                )
                Column {
                    Text(stringResource(R.string.only_this_time))
                    Text(stringResource(R.string.only_this_time_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        OutlinedTextField(
            value = state.form.qty,
            onValueChange = { value -> events.onFormChange { it.copy(qty = value.take(QTY_LENGTH)) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.qty_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            value = state.form.note,
            onValueChange = { value -> events.onFormChange { it.copy(note = value.take(ListLimits.NOTE)) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.note_label)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Button(onClick = events.onAdd, enabled = state.canAdd, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_add_to_list_button))
        }
    }
}

private const val QTY_LENGTH = 8

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun AddItemScreenPreview() {
    val stores = listOf(Store("s", "Supermarket", Store.Kind.CATEGORY), Store("p", "Pharmacy", Store.Kind.CATEGORY))
    val state =
        AddItemUiState(
            form = AddItemForm(name = "Mi"),
            suggestions = listOf(Item("m", "Milk"), Item("mi", "Mint")),
            stores = stores,
            selectedStoreIds = setOf("s"),
        )
    ShopSyncTheme(dynamicColor = false) {
        AddItemScreen(state = state, events = AddItemEvents({}, {}, {}, {}, {}), onBack = {}, onPaste = {})
    }
}
