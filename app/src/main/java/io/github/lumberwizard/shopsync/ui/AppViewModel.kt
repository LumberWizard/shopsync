package io.github.lumberwizard.shopsync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.lumberwizard.shopsync.data.HouseholdRepository
import io.github.lumberwizard.shopsync.data.JoinRequest
import io.github.lumberwizard.shopsync.data.Session
import io.github.lumberwizard.shopsync.domain.household.JoinLink
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/** Activity-scoped: the session that picks the top-level screen, and join codes arriving from links. */
@HiltViewModel
class AppViewModel
    @Inject
    constructor(
        repository: HouseholdRepository,
    ) : ViewModel() {
        private val attempts = MutableStateFlow(0)

        private val episodes = MutableStateFlow(0)
        private var wasInHousehold = false

        /** Goes up each time the user leaves or loses a household, so onboarding starts afresh. */
        val onboardingEpisode: StateFlow<Int> = episodes.asStateFlow()

        @OptIn(ExperimentalCoroutinesApi::class)
        val session: StateFlow<Session> =
            attempts
                .flatMapLatest { attempt ->
                    repository
                        .session()
                        // Only a retry shows Loading: on a plain restart the last session stays up, which keeps
                        // navigation intact when the app returns from the background.
                        .onStart { if (attempt > 0) emit(Session.Loading) }
                        .catch { emit(Session.Unavailable) }
                }.onEach(::trackEpisodes)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), Session.Loading)

        private fun trackEpisodes(session: Session) {
            when (session) {
                is Session.InHousehold -> {
                    wasInHousehold = true
                }

                is Session.NoHousehold -> {
                    if (wasInHousehold) {
                        wasInHousehold = false
                        episodes.update { it + 1 }
                    }
                }

                Session.Loading, Session.Unavailable -> {
                    Unit
                }
            }
        }

        private val pendingJoinCode = MutableStateFlow<JoinRequest?>(null)

        /** A join code from an invite link, with the household key its fragment carries, until onboarding takes it. */
        val joinCode: StateFlow<JoinRequest?> = pendingJoinCode.asStateFlow()

        fun retry() {
            attempts.update { it + 1 }
        }

        fun onLink(link: String?) {
            if (link == null) return
            val code = JoinLink.parse(link) ?: return
            pendingJoinCode.value = JoinRequest(code, JoinLink.parseKey(link))
        }

        fun consumeJoinCode() {
            pendingJoinCode.value = null
        }

        private val pendingSharedText = MutableStateFlow<String?>(null)

        /** Text shared into the app (a list from a chat), until the import screen takes it. */
        val sharedText: StateFlow<String?> = pendingSharedText.asStateFlow()

        fun onSharedText(text: String?) {
            text?.takeIf { it.isNotBlank() }?.let { pendingSharedText.value = it.take(MAX_SHARED_TEXT) }
        }

        fun consumeSharedText() {
            pendingSharedText.value = null
        }

        private companion object {
            // Keeps the Firestore listeners through configuration changes.
            const val STOP_TIMEOUT_MILLIS = 5_000L

            // Plenty for a list; keeps the import screen's saved state small.
            const val MAX_SHARED_TEXT = 10_000
        }
    }
