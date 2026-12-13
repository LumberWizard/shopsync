package io.github.lumberwizard.shopsync.ui.stores

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

/** Create or edit a store: its name, whether it's a category or one shop, and which categories a shop covers. */
@Composable
fun StoreEditorDialog(
    editor: StoreEditor,
    categories: List<Store>,
    events: StoresEvents,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = events.onEditorClose,
        modifier = modifier,
        confirmButton = {
            TextButton(onClick = events.onEditorSave, enabled = editor.canSave) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = events.onEditorClose) { Text(stringResource(R.string.action_cancel)) }
        },
        title = {
            Text(stringResource(if (editor.id == null) R.string.action_new_store else R.string.edit_store_title))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = editor.name,
                    onValueChange = { name -> events.onEditorChange { it.copy(name = name) } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.store_name_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                KindChoice(editor.kind, onChoose = { kind -> events.onEditorChange { it.copy(kind = kind) } })
                if (editor.kind == Store.Kind.STORE && categories.isNotEmpty()) {
                    Covers(editor = editor, categories = categories, events = events)
                }
                editor.id?.let { id ->
                    OutlinedButton(onClick = { events.onArchive(id, true) }) {
                        Text(stringResource(R.string.action_archive))
                    }
                }
            }
        },
    )
}

@Composable
private fun KindChoice(kind: Store.Kind, onChoose: (Store.Kind) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        for ((option, label, hint) in kindOptions) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = kind == option, role = Role.RadioButton, onClick = { onChoose(option) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = kind == option, onClick = null)
                Column {
                    Text(stringResource(label))
                    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private val kindOptions =
    listOf(
        Triple(Store.Kind.CATEGORY, R.string.kind_category, R.string.kind_category_hint),
        Triple(Store.Kind.STORE, R.string.kind_store, R.string.kind_store_hint),
    )

@Composable
private fun Covers(editor: StoreEditor, categories: List<Store>, events: StoresEvents, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(stringResource(R.string.store_covers), style = MaterialTheme.typography.titleSmall)
        for (category in categories) {
            val checked = category.id in editor.includes
            Row(
                modifier =
                    Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox) { on ->
                        events.onEditorChange {
                            it.copy(includes = if (on) it.includes + category.id else it.includes - category.id)
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Text(category.name)
            }
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun StoreEditorDialogPreview() {
    ShopSyncTheme(dynamicColor = false) {
        StoreEditorDialog(
            editor = StoreEditor("d", "Shufersal Deal", Store.Kind.STORE, setOf("p")),
            categories = listOf(Store("p", "Pharmacy", Store.Kind.CATEGORY)),
            events = StoresEvents({}, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}),
        )
    }
}
