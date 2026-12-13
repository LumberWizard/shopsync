package io.github.lumberwizard.shopsync.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.lumberwizard.shopsync.data.HouseholdRepository
import io.github.lumberwizard.shopsync.data.JoinRequest
import io.github.lumberwizard.shopsync.data.JoinResult
import io.github.lumberwizard.shopsync.data.OfflineException
import io.github.lumberwizard.shopsync.data.ServerException
import io.github.lumberwizard.shopsync.domain.crypto.LinkKey
import io.github.lumberwizard.shopsync.domain.household.InviteCode
import io.github.lumberwizard.shopsync.domain.household.JoinLink
import io.github.lumberwizard.shopsync.domain.schema.Limits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OnboardingStep { NAME, CHOOSE, CREATE, JOIN }

enum class OnboardingError {
    OFFLINE,
    INVALID_CODE,
    NOT_FOUND,
    EXPIRED,
    REFUSED,
    NEEDS_LINK,
    SCANNER_UNAVAILABLE,
    GENERIC,
}

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.NAME,
    val displayName: String = "",
    val householdName: String = "",
    val code: String = "",
    /** The household key from the link [code] came in; dropped when the code is edited. */
    val linkKey: LinkKey? = null,
    val busy: Boolean = false,
    val error: OnboardingError? = null,
) {
    fun stepAfterName(): OnboardingStep = if (code.isBlank()) OnboardingStep.CHOOSE else OnboardingStep.JOIN

    fun previousStep(): OnboardingStep =
        when (step) {
            OnboardingStep.NAME, OnboardingStep.CHOOSE -> OnboardingStep.NAME
            OnboardingStep.CREATE, OnboardingStep.JOIN -> OnboardingStep.CHOOSE
        }
}

sealed interface OnboardingEvent {
    data class NameChange(
        val value: String,
    ) : OnboardingEvent

    data object Continue : OnboardingEvent

    data object ChooseCreate : OnboardingEvent

    data object ChooseJoin : OnboardingEvent

    data object Back : OnboardingEvent

    data class HouseholdNameChange(
        val value: String,
    ) : OnboardingEvent

    data class CodeChange(
        val value: String,
    ) : OnboardingEvent

    data object Create : OnboardingEvent

    data object Join : OnboardingEvent

    /** [raw] is the scanned QR text: a join link or a bare code. */
    data class Scanned(
        val raw: String?,
    ) : OnboardingEvent

    data object ScannerUnavailable : OnboardingEvent
}

/** Name → create or join. Once a household is set, the session switches the app to the main screens. */
@HiltViewModel
class OnboardingViewModel
    @Inject
    constructor(
        private val repository: HouseholdRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(OnboardingState())
        val state: StateFlow<OnboardingState> = mutableState.asStateFlow()

        private var namePrefilled = false
        private var episode = 0

        /** Starts over (keeping the name) when the user comes back after leaving or losing a household. */
        fun startEpisode(number: Int) {
            if (number == episode) return
            episode = number
            mutableState.value = OnboardingState(displayName = state.value.displayName)
        }

        /** The name saved from an earlier household, if any. Applied once so it never overwrites typing. */
        fun prefillName(name: String?) {
            if (namePrefilled || name.isNullOrBlank()) return
            namePrefilled = true
            mutableState.update { if (it.displayName.isEmpty()) it.copy(displayName = name) else it }
        }

        /** A code from a join link: go straight to joining, after the name if it's still missing. */
        fun prefillCode(request: JoinRequest) {
            mutableState.update {
                it.copy(
                    code = InviteCode.format(request.code),
                    linkKey = request.key,
                    step = if (it.step == OnboardingStep.NAME) OnboardingStep.NAME else OnboardingStep.JOIN,
                    error = null,
                )
            }
        }

        fun onEvent(event: OnboardingEvent) {
            when (event) {
                is OnboardingEvent.NameChange -> {
                    edit { copy(displayName = event.value.take(Limits.PERSON_NAME)) }
                }

                OnboardingEvent.Continue -> {
                    edit { if (displayName.isBlank()) this else copy(step = stepAfterName()) }
                }

                OnboardingEvent.ChooseCreate -> {
                    edit { copy(step = OnboardingStep.CREATE) }
                }

                OnboardingEvent.ChooseJoin -> {
                    edit { copy(step = OnboardingStep.JOIN) }
                }

                OnboardingEvent.Back -> {
                    edit { copy(step = previousStep()) }
                }

                is OnboardingEvent.HouseholdNameChange -> {
                    edit {
                        copy(
                            householdName = event.value.take(Limits.HOUSEHOLD_NAME),
                        )
                    }
                }

                is OnboardingEvent.CodeChange -> {
                    edit { copy(code = event.value.take(MAX_CODE_INPUT), linkKey = null) }
                }

                OnboardingEvent.Create -> {
                    create()
                }

                OnboardingEvent.Join -> {
                    join(state.value.code, state.value.linkKey)
                }

                is OnboardingEvent.Scanned -> {
                    onScanned(event.raw)
                }

                OnboardingEvent.ScannerUnavailable -> {
                    fail(OnboardingError.SCANNER_UNAVAILABLE)
                }
            }
        }

        private fun edit(change: OnboardingState.() -> OnboardingState) {
            mutableState.update { it.change().copy(error = null) }
        }

        private fun onScanned(raw: String?) {
            val code = raw?.let(JoinLink::parse)
            if (code == null) {
                fail(OnboardingError.INVALID_CODE)
            } else {
                val key = raw?.let(JoinLink::parseKey)
                mutableState.update { it.copy(code = InviteCode.format(code), linkKey = key) }
                join(code, key)
            }
        }

        private fun create() {
            val current = state.value
            val householdName = current.householdName.trim()
            if (current.busy || householdName.isEmpty()) return
            runBusy { repository.create(current.displayName.trim(), householdName) }
        }

        private fun join(input: String, key: LinkKey?) {
            val current = state.value
            if (current.busy) return
            val code = JoinLink.parse(input)
            if (code == null) {
                fail(OnboardingError.INVALID_CODE)
                return
            }
            runBusy {
                when (repository.join(current.displayName.trim(), JoinRequest(code, key))) {
                    JoinResult.JOINED -> null
                    JoinResult.INVALID_CODE -> OnboardingError.INVALID_CODE
                    JoinResult.NOT_FOUND -> OnboardingError.NOT_FOUND
                    JoinResult.EXPIRED -> OnboardingError.EXPIRED
                    JoinResult.REFUSED -> OnboardingError.REFUSED
                    JoinResult.NEEDS_LINK -> OnboardingError.NEEDS_LINK
                }
            }
        }

        /**
         * Runs [action] with the busy flag set; a non-null [OnboardingError] result is shown. On success the session
         * replaces this screen, but the flag is still cleared so the form can never stay stuck on "Working…".
         */
        private fun runBusy(action: suspend () -> Any?) {
            mutableState.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                val error =
                    try {
                        action() as? OnboardingError
                    } catch (expected: OfflineException) {
                        OnboardingError.OFFLINE
                    } catch (expected: ServerException) {
                        OnboardingError.GENERIC
                    }
                mutableState.update { it.copy(busy = false, error = error) }
            }
        }

        private fun fail(error: OnboardingError) {
            mutableState.update { it.copy(busy = false, error = error) }
        }

        companion object {
            private const val MAX_CODE_INPUT = 64
        }
    }
