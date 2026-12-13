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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.data.Session
import io.github.lumberwizard.shopsync.ui.additem.AddItemRoute
import io.github.lumberwizard.shopsync.ui.home.HomeActions
import io.github.lumberwizard.shopsync.ui.home.HomeRoute
import io.github.lumberwizard.shopsync.ui.household.HouseholdRoute
import io.github.lumberwizard.shopsync.ui.importing.ImportRoute
import io.github.lumberwizard.shopsync.ui.item.ItemDetailRoute
import io.github.lumberwizard.shopsync.ui.onboarding.OnboardingRoute
import io.github.lumberwizard.shopsync.ui.storelist.StoreListActions
import io.github.lumberwizard.shopsync.ui.storelist.StoreListRoute
import io.github.lumberwizard.shopsync.ui.stores.StoresRoute
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

private const val HOME = "home"
private const val HOUSEHOLD = "household"
private const val STORES = "stores"
private const val ALL = "all"
private const val STORE = "store/{store}"
private const val ADD = "add?store={store}"
private const val IMPORT = "import?store={store}"
private const val ITEM = "item/{item}"
private const val STORE_ARG = "store"
private const val ITEM_ARG = "item"

private fun storeRoute(id: String) = "store/$id"

private fun addRoute(storeId: String?) = if (storeId == null) "add" else "add?store=$storeId"

private fun importRoute(storeId: String?) = if (storeId == null) "import" else "import?store=$storeId"

private fun itemRoute(id: String) = "item/$id"

private val optionalStore =
    listOf(
        navArgument(STORE_ARG) {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
    )

/** Picks onboarding or the main screens from the session. */
@Composable
fun ShopSyncRoot(modifier: Modifier = Modifier, viewModel: AppViewModel = hiltViewModel()) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val joinCode by viewModel.joinCode.collectAsStateWithLifecycle()
    val onboardingEpisode by viewModel.onboardingEpisode.collectAsStateWithLifecycle()
    val sharedText by viewModel.sharedText.collectAsStateWithLifecycle()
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
            MainNavHost(
                session = current,
                sharedText = sharedText,
                onSharedTextTake = viewModel::consumeSharedText,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun MainNavHost(
    session: Session.InHousehold,
    sharedText: String?,
    onSharedTextTake: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val scope = remember(session.household.id, session.uid) { ListScope(session.household.id, session.uid) }
    // Shared text waits here for the import screen; a paste opened from Add starts empty.
    var importText by rememberSaveable { mutableStateOf("") }
    val takeSharedText by rememberUpdatedState(onSharedTextTake)
    LaunchedEffect(sharedText) {
        if (sharedText != null) {
            importText = sharedText
            takeSharedText()
            navController.navigate(importRoute(null))
        }
    }
    val back: () -> Unit = { navController.popBackStack() }
    NavHost(navController = navController, startDestination = HOME, modifier = modifier) {
        composable(HOME) {
            HomeRoute(
                scope = scope,
                householdName = session.household.name,
                locked = session.household.locked,
                actions =
                    HomeActions(
                        onOpenStore = { id -> navController.navigate(storeRoute(id)) },
                        onOpenAll = { navController.navigate(ALL) },
                        onAdd = { navController.navigate(addRoute(null)) },
                        onOpenStores = { navController.navigate(STORES) { launchSingleTop = true } },
                        onOpenHousehold = { navController.navigate(HOUSEHOLD) { launchSingleTop = true } },
                    ),
            )
        }
        composable(HOUSEHOLD) {
            HouseholdRoute(household = session.household, myUid = session.uid, onBack = back)
        }
        composable(STORES) { StoresRoute(scope = scope, onBack = back) }
        listScreens(
            scope = scope,
            navController = navController,
            importText = { importText },
            onPasteOpen = { importText = "" },
        )
    }
}

/** The store lists and the screens that add to and edit them. */
private fun NavGraphBuilder.listScreens(
    scope: ListScope,
    navController: NavController,
    importText: () -> String,
    onPasteOpen: () -> Unit,
) {
    val back: () -> Unit = { navController.popBackStack() }
    composable(ALL) { StoreListDestination(scope, null, navController) }
    composable(STORE) { entry -> StoreListDestination(scope, entry.arguments?.getString(STORE_ARG), navController) }
    composable(ADD, arguments = optionalStore) { entry ->
        val storeId = entry.arguments?.getString(STORE_ARG)
        AddItemRoute(
            scope = scope,
            storeId = storeId,
            onBack = back,
            onPaste = {
                onPasteOpen()
                navController.navigate(importRoute(storeId))
            },
        )
    }
    composable(IMPORT, arguments = optionalStore) { entry ->
        val context = LocalContext.current
        ImportRoute(
            scope = scope,
            storeId = entry.arguments?.getString(STORE_ARG),
            initialText = importText(),
            onDone = { count ->
                Toast.makeText(context, context.getString(R.string.added_items, count), Toast.LENGTH_SHORT).show()
                navController.popBackStack(HOME, inclusive = false)
            },
            onBack = back,
        )
    }
    composable(ITEM) { entry ->
        ItemDetailRoute(scope = scope, itemId = entry.arguments?.getString(ITEM_ARG).orEmpty(), onBack = back)
    }
}

@Composable
private fun StoreListDestination(scope: ListScope, storeId: String?, navController: NavController) {
    StoreListRoute(
        scope = scope,
        storeId = storeId,
        actions =
            StoreListActions(
                onBack = { navController.popBackStack() },
                onAdd = { navController.navigate(addRoute(storeId)) },
                onOpenItem = { navController.navigate(itemRoute(it)) },
            ),
    )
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
