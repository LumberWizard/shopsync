package io.github.lumberwizard.shopsync

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.lumberwizard.shopsync.ui.AppViewModel
import io.github.lumberwizard.shopsync.ui.ShopSyncRoot
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    // The same activity-scoped instance ShopSyncRoot gets from hiltViewModel().
    private val appViewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) intent?.let(::handle)
        setContent {
            ShopSyncTheme {
                ShopSyncRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) {
            appViewModel.onSharedText(intent.getStringExtra(Intent.EXTRA_TEXT))
        } else {
            appViewModel.onLink(intent.dataString)
        }
    }
}
