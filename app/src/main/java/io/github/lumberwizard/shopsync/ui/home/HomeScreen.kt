package io.github.lumberwizard.shopsync.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

/** The household's front page. Store lists replace the placeholder text in milestone 3. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(householdName: String, onOpenHousehold: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(householdName) },
                actions = {
                    IconButton(onClick = onOpenHousehold) {
                        Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.household_title))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.home_lists_coming),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun HomeScreenPreview() {
    ShopSyncTheme(dynamicColor = false) { HomeScreen(householdName = "Cohen", onOpenHousehold = {}) }
}
