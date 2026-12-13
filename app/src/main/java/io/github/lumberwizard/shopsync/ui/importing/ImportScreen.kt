package io.github.lumberwizard.shopsync.ui.importing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.ui.common.BackTopBar
import io.github.lumberwizard.shopsync.ui.common.EmptyText
import io.github.lumberwizard.shopsync.ui.common.StoreChips
import io.github.lumberwizard.shopsync.ui.common.formatQty
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@Composable
fun ImportRoute(
    scope: ListScope,
    storeId: String?,
    initialText: String,
    onDone: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ImportViewModel =
        hiltViewModel<ImportViewModel, ImportViewModel.Factory> { it.create(scope, storeId, initialText) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val events =
        remember(viewModel) {
            ImportEvents(
                onTextChange = viewModel::onTextChange,
                onPreview = viewModel::preview,
                onEditText = viewModel::editText,
                onRowChange = viewModel::updateRow,
                onAdd = viewModel::add,
            )
        }
    val count = state.addedCount
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(count) { if (count != null) done(count) }
    ImportScreen(state = state, events = events, onBack = onBack, modifier = modifier)
}

/** Paste a list, check what was understood, add it all. */
@Composable
fun ImportScreen(state: ImportUiState, events: ImportEvents, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val rows = state.rows
    Scaffold(
        modifier = modifier,
        topBar = { BackTopBar(title = stringResource(R.string.action_paste_list), onBack = onBack) },
        bottomBar = {
            BottomAppBar {
                if (rows == null) {
                    Button(onClick = events.onPreview, enabled = state.text.isNotBlank(), modifier = barButton) {
                        Text(stringResource(R.string.action_preview))
                    }
                } else {
                    OutlinedButton(onClick = events.onEditText, modifier = barButton) {
                        Text(stringResource(R.string.action_edit_text))
                    }
                    Button(onClick = events.onAdd, enabled = state.includedCount > 0, modifier = barButton) {
                        Text(stringResource(R.string.action_add_items, state.includedCount))
                    }
                }
            }
        },
    ) { padding ->
        val content = Modifier.padding(padding)
        when {
            rows == null -> TextInput(text = state.text, onTextChange = events.onTextChange, modifier = content)
            rows.isEmpty() -> EmptyText(stringResource(R.string.import_nothing), content)
            else -> PreviewList(rows, state.stores, onRowChange = events.onRowChange, modifier = content)
        }
    }
}

private val barButton = Modifier.padding(horizontal = 8.dp)

@Composable
private fun TextInput(text: String, onTextChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = text,
        onValueChange = { onTextChange(it.take(MAX_TEXT)) },
        modifier = modifier.fillMaxSize().padding(16.dp),
        label = { Text(stringResource(R.string.import_text_label)) },
    )
}

@Composable
private fun PreviewList(
    rows: List<ImportRowUi>,
    stores: List<Store>,
    onRowChange: (Int, (ImportRowEdit) -> ImportRowEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var choosing by rememberSaveable { mutableStateOf<Int?>(null) }
    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        itemsIndexed(rows) { index, row ->
            PreviewRow(
                row = row,
                stores = stores,
                onRowChange = { transform -> onRowChange(index, transform) },
                onChooseStores = { choosing = index },
            )
            HorizontalDivider()
        }
    }
    choosing?.let { index ->
        rows.getOrNull(index)?.let { row ->
            ChooseStores(
                stores = stores,
                selected = row.edit.storeIds,
                onToggle = { id -> onRowChange(index) { it.copy(storeIds = it.storeIds.toggle(id)) } },
                onDismiss = { choosing = null },
            )
        }
    }
}

@Composable
private fun PreviewRow(
    row: ImportRowUi,
    stores: List<Store>,
    onRowChange: ((ImportRowEdit) -> ImportRowEdit) -> Unit,
    onChooseStores: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = row.edit.included,
            onCheckedChange = { checked -> onRowChange { it.copy(included = checked) } },
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(
                value = row.edit.name,
                onValueChange = { name -> onRowChange { it.copy(name = name) } },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = row.edit.included,
            )
            val qty =
                row.edit.qty
                    ?.let { "× ${formatQty(it)} · " }
                    .orEmpty()
            val known = stringResource(if (row.known) R.string.import_known else R.string.import_new)
            Text("$qty$known", style = MaterialTheme.typography.bodySmall)
            val names = stores.filter { it.id in row.edit.storeIds }.joinToString { it.name }
            TextButton(
                onClick = onChooseStores,
                enabled = row.edit.included,
                modifier = Modifier.heightIn(min = 32.dp),
            ) {
                Text(names.ifEmpty { stringResource(R.string.no_store) })
            }
        }
    }
}

@Composable
private fun ChooseStores(
    stores: List<Store>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } },
        title = { Text(stringResource(R.string.choose_stores)) },
        text = {
            if (stores.isEmpty()) {
                Text(stringResource(R.string.no_stores_hint))
            } else {
                StoreChips(stores = stores, selected = selected, onToggle = onToggle)
            }
        },
    )
}

private fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id

/** Enough for a long recipe or WhatsApp list; keeps the saved state small. */
private const val MAX_TEXT = 10_000

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun ImportScreenPreview() {
    val stores = listOf(Store("s", "Supermarket", Store.Kind.CATEGORY))
    val rows =
        listOf(
            ImportRowUi(ImportRowEdit("Milk", 2.0, setOf("s")), known = true),
            ImportRowUi(ImportRowEdit("Tahini", null, emptySet()), known = false),
        )
    ShopSyncTheme(dynamicColor = false) {
        ImportScreen(
            state = ImportUiState(text = "milk x2, tahini", rows = rows, stores = stores),
            events = ImportEvents({}, {}, {}, { _, _ -> }, {}),
            onBack = {},
        )
    }
}
