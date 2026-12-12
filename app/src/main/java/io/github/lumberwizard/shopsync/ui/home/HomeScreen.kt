package io.github.lumberwizard.shopsync.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

/** Placeholder until household setup (milestone 2) lands; the buttons are wired up there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onCreateHousehold: () -> Unit, onJoinHousehold: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(stringResource(R.string.home_title)) }) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.home_empty_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(R.string.home_empty_body),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onCreateHousehold, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_create_household))
            }
            OutlinedButton(onClick = onJoinHousehold, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_join_household))
            }
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun HomeScreenPreview() {
    ShopSyncTheme(dynamicColor = false) { HomeScreen(onCreateHousehold = {}, onJoinHousehold = {}) }
}
