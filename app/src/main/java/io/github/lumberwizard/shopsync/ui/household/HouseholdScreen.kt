package io.github.lumberwizard.shopsync.ui.household

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumberwizard.shopsync.BuildConfig
import io.github.lumberwizard.shopsync.R
import io.github.lumberwizard.shopsync.data.Invite
import io.github.lumberwizard.shopsync.domain.household.Household
import io.github.lumberwizard.shopsync.domain.household.InviteCode
import io.github.lumberwizard.shopsync.domain.household.JoinLink
import io.github.lumberwizard.shopsync.domain.household.Member
import io.github.lumberwizard.shopsync.ui.common.QrCode
import io.github.lumberwizard.shopsync.ui.theme.ShopSyncTheme

@Composable
fun HouseholdRoute(
    household: Household,
    myUid: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HouseholdViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    HouseholdScreen(
        household = household,
        myUid = myUid,
        state = state,
        onEvent = { viewModel.onEvent(it, household) },
        onShareInvite = { context.shareInvite(it) },
        onBack = onBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HouseholdScreen(
    household: Household,
    myUid: String,
    state: HouseholdUiState,
    onEvent: (HouseholdEvent) -> Unit,
    onShareInvite: (Invite) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(household.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.error?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
            MembersSection(household.members, myUid, onEvent)
            HorizontalDivider()
            InviteSection(state, onEvent, onShareInvite)
            HorizontalDivider()
            RecoverySection(household.recoveryCode, state.busy, onEvent)
            HorizontalDivider()
            OutlinedButton(
                onClick = { onEvent(HouseholdEvent.Request(PendingConfirm.Leave)) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.action_leave))
            }
        }
    }
    state.confirm?.let { ConfirmDialog(it, onEvent) }
}

@Composable
private fun ColumnScope.MembersSection(members: List<Member>, myUid: String, onEvent: (HouseholdEvent) -> Unit) {
    Text(stringResource(R.string.household_members), style = MaterialTheme.typography.titleMedium)
    members.forEach { member ->
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val label = if (member.uid == myUid) stringResource(R.string.member_me, member.name) else member.name
            Text(label, modifier = Modifier.weight(1f))
            if (member.uid != myUid) {
                IconButton(onClick = { onEvent(HouseholdEvent.Request(PendingConfirm.RemoveMember(member))) }) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.action_remove_member, member.name),
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.InviteSection(
    state: HouseholdUiState,
    onEvent: (HouseholdEvent) -> Unit,
    onShareInvite: (Invite) -> Unit,
) {
    Text(stringResource(R.string.invite_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.invite_body))
    val invite = state.invite
    if (invite != null) {
        QrCode(
            text = invite.link(),
            contentDescription = stringResource(R.string.invite_qr_description),
            modifier =
                Modifier
                    .widthIn(max = 280.dp)
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally),
        )
        Button(onClick = { onShareInvite(invite) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Share, contentDescription = null)
            Text(stringResource(R.string.action_share), modifier = Modifier.padding(start = 8.dp))
        }
        // The code alone can't carry the key: typing it works only once the invite holds the key wrapped by it.
        if (invite.typable) {
            Text(stringResource(R.string.invite_body_typed))
            CodeText(invite.code, Modifier.align(Alignment.CenterHorizontally))
        } else {
            TextButton(
                onClick = { onEvent(HouseholdEvent.ShowTypedCode) },
                enabled = !state.busy,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.action_show_typed_code))
            }
        }
    } else {
        Button(
            onClick = { onEvent(HouseholdEvent.CreateInvite) },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.action_create_invite))
        }
    }
}

@Composable
private fun ColumnScope.RecoverySection(recoveryCode: String, busy: Boolean, onEvent: (HouseholdEvent) -> Unit) {
    Text(stringResource(R.string.recovery_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.recovery_body))
    CodeText(recoveryCode, Modifier.align(Alignment.CenterHorizontally))
    TextButton(
        onClick = { onEvent(HouseholdEvent.Request(PendingConfirm.RegenerateRecovery)) },
        enabled = !busy,
        modifier = Modifier.align(Alignment.End),
    ) {
        Text(stringResource(R.string.action_regenerate))
    }
}

@Composable
private fun CodeText(code: String, modifier: Modifier = Modifier) {
    Text(
        text = InviteCode.format(code),
        style = MaterialTheme.typography.titleLarge,
        fontFamily = FontFamily.Monospace,
        modifier = modifier,
    )
}

@Composable
private fun ConfirmDialog(confirm: PendingConfirm, onEvent: (HouseholdEvent) -> Unit) {
    val (title, body, action) =
        when (confirm) {
            is PendingConfirm.RemoveMember -> {
                Triple(
                    stringResource(R.string.remove_member_title, confirm.member.name),
                    stringResource(R.string.remove_member_body),
                    stringResource(R.string.action_remove),
                )
            }

            PendingConfirm.RegenerateRecovery -> {
                Triple(
                    stringResource(R.string.regenerate_title),
                    stringResource(R.string.regenerate_body),
                    stringResource(R.string.action_regenerate),
                )
            }

            PendingConfirm.Leave -> {
                Triple(
                    stringResource(R.string.leave_title),
                    stringResource(R.string.leave_body),
                    stringResource(R.string.action_leave_confirm),
                )
            }
        }
    AlertDialog(
        onDismissRequest = { onEvent(HouseholdEvent.Dismiss) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = { onEvent(HouseholdEvent.Confirm) }) { Text(action) } },
        dismissButton = {
            TextButton(onClick = { onEvent(HouseholdEvent.Dismiss) }) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun HouseholdError.message(): Int =
    when (this) {
        HouseholdError.OFFLINE -> R.string.error_offline
        HouseholdError.GENERIC -> R.string.error_generic
    }

/** The invite link, with the household key in its fragment. */
private fun Invite.link(): String = JoinLink.build(code, BuildConfig.WEB_HOST, linkKey)

private fun Context.shareInvite(invite: Invite) {
    val text = getString(R.string.invite_share_text, invite.link())
    val send =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
    startActivity(Intent.createChooser(send, null))
}

@Preview(showBackground = true, heightDp = 1100)
@Preview(showBackground = true, heightDp = 1100, locale = "iw")
@Composable
private fun HouseholdScreenPreview() {
    ShopSyncTheme(dynamicColor = false) {
        HouseholdScreen(
            household =
                Household(
                    id = "h",
                    name = "Cohen",
                    members = listOf(Member("a", "Dana"), Member("b", "Yoni")),
                    recoveryCode = "0123456789ABCDEF",
                ),
            myUid = "a",
            state = HouseholdUiState(invite = Invite("ABCDEFGHJKMN", 0, typable = true)),
            onEvent = {},
            onShareInvite = {},
            onBack = {},
        )
    }
}
