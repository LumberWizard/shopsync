package io.github.lumberwizard.shopsync.ui

import io.github.lumberwizard.shopsync.data.JoinRequest
import io.github.lumberwizard.shopsync.data.Session
import io.github.lumberwizard.shopsync.domain.crypto.LinkKey
import io.github.lumberwizard.shopsync.domain.household.Household
import io.github.lumberwizard.shopsync.domain.household.Member
import io.github.lumberwizard.shopsync.testing.FakeHouseholdRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeHouseholdRepository()

    // Lazy: AppViewModel starts collecting on construction, which must happen after the rule installs Main.
    private val viewModel by lazy { AppViewModel(repository) }
    private val household = Household("h1", "Cohen", listOf(Member("a", "Dana")), "0123456789ABCDEF")

    @Test
    fun `join links leave their code until it is taken`() {
        viewModel.onLink("shopsync://join?code=abcd-efgh-jkmn")
        assertEquals(JoinRequest("ABCDEFGHJKMN"), viewModel.joinCode.value)
        viewModel.consumeJoinCode()
        assertNull(viewModel.joinCode.value)
    }

    @Test
    fun `join links keep the household key from their fragment`() {
        val key = LinkKey(2, ByteArray(32) { it.toByte() })
        viewModel.onLink("https://shopsync-dev.web.app/join?code=ABCDEFGHJKMN#k=${key.encode()}")
        assertEquals(JoinRequest("ABCDEFGHJKMN", key), viewModel.joinCode.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `leaving a household starts a new onboarding episode`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.session.collect {} }
            // runCurrent after each step: flatMapLatest hands values over between coroutines, and an unprocessed
            // value would be conflated away by the next one.
            repository.sessionFlow.value = Session.NoHousehold("a", null)
            runCurrent()
            assertEquals(0, viewModel.onboardingEpisode.value)
            repository.sessionFlow.value = Session.InHousehold("a", "Dana", household)
            runCurrent()
            repository.sessionFlow.value = Session.NoHousehold("a", "Dana")
            runCurrent()
            assertEquals(1, viewModel.onboardingEpisode.value)
        }

    @Test
    fun `other links are ignored`() {
        viewModel.onLink(null)
        viewModel.onLink("https://example.com/")
        assertNull(viewModel.joinCode.value)
    }
}
