package io.github.lumberwizard.shopsync.ui.household

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.lumberwizard.shopsync.data.HouseholdRepository
import io.github.lumberwizard.shopsync.data.Invite
import io.github.lumberwizard.shopsync.data.OfflineException
import io.github.lumberwizard.shopsync.data.ServerException
import io.github.lumberwizard.shopsync.domain.household.Household
import io.github.lumberwizard.shopsync.domain.household.Member
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class HouseholdError { OFFLINE, GENERIC }

/** An action waiting for the user to confirm it in a dialog. */
sealed interface PendingConfirm {
    data class RemoveMember(
        val member: Member,
    ) : PendingConfirm

    data object RegenerateRecovery : PendingConfirm

    data object Leave : PendingConfirm
}

data class HouseholdUiState(
    val invite: Invite? = null,
    val busy: Boolean = false,
    val confirm: PendingConfirm? = null,
    val error: HouseholdError? = null,
)

sealed interface HouseholdEvent {
    data object CreateInvite : HouseholdEvent

    /** Reveals the invite's code for typing, which puts the household key (wrapped by the code) on the invite. */
    data object ShowTypedCode : HouseholdEvent

    data class Request(
        val confirm: PendingConfirm,
    ) : HouseholdEvent

    data object Confirm : HouseholdEvent

    data object Dismiss : HouseholdEvent
}

/** Membership actions. The household itself comes from the session, so it is passed in with each event. */
@HiltViewModel
class HouseholdViewModel
    @Inject
    constructor(
        private val repository: HouseholdRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(HouseholdUiState())
        val state: StateFlow<HouseholdUiState> = mutableState.asStateFlow()

        fun onEvent(event: HouseholdEvent, household: Household) {
            when (event) {
                HouseholdEvent.CreateInvite -> createInvite(household)
                HouseholdEvent.ShowTypedCode -> showTypedCode()
                is HouseholdEvent.Request -> mutableState.update { it.copy(confirm = event.confirm, error = null) }
                HouseholdEvent.Confirm -> confirm(household)
                HouseholdEvent.Dismiss -> mutableState.update { it.copy(confirm = null, error = null) }
            }
        }

        private fun createInvite(household: Household) {
            runBusy {
                val invite = repository.createInvite(household.id)
                mutableState.update { it.copy(invite = invite) }
            }
        }

        private fun showTypedCode() {
            val invite = state.value.invite ?: return
            if (invite.typable) return
            runBusy {
                val typable = repository.makeTypable(invite)
                mutableState.update { it.copy(invite = typable) }
            }
        }

        private fun confirm(household: Household) {
            val pending = state.value.confirm ?: return
            mutableState.update { it.copy(confirm = null) }
            runBusy {
                when (pending) {
                    is PendingConfirm.RemoveMember -> {
                        repository.removeMember(household.id, pending.member.uid)
                    }

                    PendingConfirm.RegenerateRecovery -> {
                        repository.regenerateRecoveryCode(household)
                    }

                    PendingConfirm.Leave -> {
                        repository.leave(household.id)
                    }
                }
            }
        }

        private fun runBusy(action: suspend () -> Unit) {
            if (state.value.busy) return
            mutableState.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                val error =
                    try {
                        action()
                        null
                    } catch (expected: OfflineException) {
                        HouseholdError.OFFLINE
                    } catch (expected: ServerException) {
                        HouseholdError.GENERIC
                    }
                mutableState.update { it.copy(busy = false, error = error) }
            }
        }
    }
