package io.github.lumberwizard.shopsync.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.JoinRequest
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

/**
 * [episode] changes each time the user arrives here from a household, which starts the flow afresh.
 * [joinCode] comes from an invite link, with its household key; [onJoinCodeTake] tells the caller it was applied.
 * [removed] shows a notice when another member just removed this user.
 */
@Composable
fun OnboardingRoute(
    episode: Int,
    initialName: String?,
    joinCode: JoinRequest?,
    removed: Boolean,
    onJoinCodeTake: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnJoinCodeTake by rememberUpdatedState(onJoinCodeTake)
    // Declared first so a new episode resets before the name and link code are applied.
    LaunchedEffect(episode) { viewModel.startEpisode(episode) }
    LaunchedEffect(initialName) { viewModel.prefillName(initialName) }
    LaunchedEffect(joinCode) {
        if (joinCode != null) {
            viewModel.prefillCode(joinCode)
            currentOnJoinCodeTake()
        }
    }
    val context = LocalContext.current
    OnboardingScreen(
        state = state,
        removed = removed,
        onEvent = viewModel::onEvent,
        onScan = {
            val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            GmsBarcodeScanning
                .getClient(context, options)
                .startScan()
                .addOnSuccessListener { viewModel.onEvent(OnboardingEvent.Scanned(it.rawValue)) }
                .addOnFailureListener { viewModel.onEvent(OnboardingEvent.ScannerUnavailable) }
        },
        modifier = modifier,
    )
}

@Composable
fun OnboardingScreen(
    state: OnboardingState,
    removed: Boolean,
    onEvent: (OnboardingEvent) -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = state.step != OnboardingStep.NAME && !state.busy) { onEvent(OnboardingEvent.Back) }
    Scaffold(modifier = modifier) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineMedium)
            if (removed && state.step == OnboardingStep.NAME) {
                Text(stringResource(R.string.removed_from_household), color = MaterialTheme.colorScheme.error)
            }
            when (state.step) {
                OnboardingStep.NAME -> NameStep(state, onEvent)
                OnboardingStep.CHOOSE -> ChooseStep(onEvent)
                OnboardingStep.CREATE -> CreateStep(state, onEvent)
                OnboardingStep.JOIN -> JoinStep(state, onEvent, onScan)
            }
            state.error?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun ColumnScope.NameStep(state: OnboardingState, onEvent: (OnboardingEvent) -> Unit) {
    OutlinedTextField(
        value = state.displayName,
        onValueChange = { onEvent(OnboardingEvent.NameChange(it)) },
        label = { Text(stringResource(R.string.onboarding_name_label)) },
        supportingText = { Text(stringResource(R.string.onboarding_name_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { onEvent(OnboardingEvent.Continue) }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onEvent(OnboardingEvent.Continue) },
        enabled = state.displayName.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.action_continue))
    }
}

@Composable
private fun ColumnScope.ChooseStep(onEvent: (OnboardingEvent) -> Unit) {
    Text(stringResource(R.string.onboarding_choose_title), style = MaterialTheme.typography.titleMedium)
    Button(onClick = { onEvent(OnboardingEvent.ChooseCreate) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.action_create_household))
    }
    OutlinedButton(onClick = { onEvent(OnboardingEvent.ChooseJoin) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.action_join_household))
    }
    BackButton(onEvent)
}

@Composable
private fun ColumnScope.CreateStep(state: OnboardingState, onEvent: (OnboardingEvent) -> Unit) {
    OutlinedTextField(
        value = state.householdName,
        onValueChange = { onEvent(OnboardingEvent.HouseholdNameChange(it)) },
        label = { Text(stringResource(R.string.household_name_label)) },
        singleLine = true,
        enabled = !state.busy,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onEvent(OnboardingEvent.Create) }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onEvent(OnboardingEvent.Create) },
        enabled = !state.busy && state.householdName.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(if (state.busy) R.string.working else R.string.action_create))
    }
    BackButton(onEvent, enabled = !state.busy)
}

@Composable
private fun ColumnScope.JoinStep(state: OnboardingState, onEvent: (OnboardingEvent) -> Unit, onScan: () -> Unit) {
    Text(stringResource(R.string.onboarding_join_body))
    Button(onClick = onScan, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.action_scan_qr))
    }
    OutlinedTextField(
        value = state.code,
        onValueChange = { onEvent(OnboardingEvent.CodeChange(it)) },
        label = { Text(stringResource(R.string.invite_code_label)) },
        singleLine = true,
        enabled = !state.busy,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onEvent(OnboardingEvent.Join) }),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(
        onClick = { onEvent(OnboardingEvent.Join) },
        enabled = !state.busy && state.code.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(if (state.busy) R.string.working else R.string.action_join))
    }
    BackButton(onEvent, enabled = !state.busy)
}

@Composable
private fun BackButton(onEvent: (OnboardingEvent) -> Unit, enabled: Boolean = true) {
    TextButton(onClick = { onEvent(OnboardingEvent.Back) }, enabled = enabled) {
        Text(stringResource(R.string.action_back))
    }
}

@StringRes
private fun OnboardingError.message(): Int =
    when (this) {
        OnboardingError.OFFLINE -> R.string.error_offline
        OnboardingError.INVALID_CODE -> R.string.error_invalid_code
        OnboardingError.NOT_FOUND -> R.string.error_code_not_found
        OnboardingError.EXPIRED -> R.string.error_code_expired
        OnboardingError.REFUSED -> R.string.error_join_refused
        OnboardingError.NEEDS_LINK -> R.string.error_code_needs_link
        OnboardingError.SCANNER_UNAVAILABLE -> R.string.error_scanner_unavailable
        OnboardingError.GENERIC -> R.string.error_generic
    }

@Preview(showBackground = true)
@Preview(showBackground = true, locale = "iw")
@Composable
private fun JoinStepPreview() {
    ShopSyncTheme(dynamicColor = false) {
        OnboardingScreen(
            state = OnboardingState(step = OnboardingStep.JOIN, code = "ABCD-EFGH", error = OnboardingError.EXPIRED),
            removed = false,
            onEvent = {},
            onScan = {},
        )
    }
}
