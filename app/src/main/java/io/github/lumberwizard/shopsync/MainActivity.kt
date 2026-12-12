package io.github.lumberwizard.shopsync

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.github.lumberwizard.shopsync.ui.home.HomeScreen
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShopSyncTheme {
                // Household setup is wired up in milestone 2.
                HomeScreen(onCreateHousehold = {}, onJoinHousehold = {})
            }
        }
    }
}
