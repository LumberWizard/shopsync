package io.github.lumberwizard.shopsync.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.Session
import io.github.lumberwizard.shopsync.ui.home.HomeScreen
import io.github.lumberwizard.shopsync.ui.household.HouseholdRoute
import io.github.lumberwizard.shopsync.ui.onboarding.OnboardingRoute
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

private const val HOME = "home"
private const val HOUSEHOLD = "household"

/** Picks onboarding or the main screens from the session. */
@Composable
fun ShopSyncRoot(modifier: Modifier = Modifier, viewModel: AppViewModel = hiltViewModel()) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val joinCode by viewModel.joinCode.collectAsStateWithLifecycle()
    val onboardingEpisode by viewModel.onboardingEpisode.collectAsStateWithLifecycle()
    when (val current = session) {
        Session.Loading -> {
            LoadingScreen(modifier)
        }

        Session.Unavailable -> {
            UnavailableScreen(onRetry = viewModel::retry, modifier = modifier)
        }

        is Session.NoHousehold -> {
            OnboardingRoute(
                episode = onboardingEpisode,
                initialName = current.displayName,
                joinCode = joinCode,
                removed = current.removed,
                onJoinCodeTake = viewModel::consumeJoinCode,
                modifier = modifier,
            )
        }

        is Session.InHousehold -> {
            // An invite link opened while already in a household: say so instead of keeping it for later.
            val context = LocalContext.current
            LaunchedEffect(joinCode) {
                if (joinCode != null) {
                    viewModel.consumeJoinCode()
                    Toast.makeText(context, R.string.already_in_household, Toast.LENGTH_LONG).show()
                }
            }
            MainNavHost(session = current, modifier = modifier)
        }
    }
}

@Composable
private fun MainNavHost(session: Session.InHousehold, modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = HOME, modifier = modifier) {
        composable(HOME) {
            HomeScreen(
                householdName = session.household.name,
                onOpenHousehold = { navController.navigate(HOUSEHOLD) { launchSingleTop = true } },
            )
        }
        composable(HOUSEHOLD) {
            HouseholdRoute(
                household = session.household,
                myUid = session.uid,
                onBack = { navController.popBackStack() },
            )
        }
    }
}

@Composable
private fun LoadingScreen(modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
private fun UnavailableScreen(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.unavailable_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.unavailable_body),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun UnavailableScreenPreview() {
    ShopSyncTheme(dynamicColor = false) { UnavailableScreen(onRetry = {}) }
}
