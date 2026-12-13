package io.github.lumberwizard.shopsync.ui.onboarding

import io.github.lumberwizard.shopsync.data.JoinResult
import io.github.lumberwizard.shopsync.data.OfflineException
import io.github.lumberwizard.shopsync.testing.FakeHouseholdRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OnboardingViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeHouseholdRepository()
    private val viewModel = OnboardingViewModel(repository)

    private fun send(vararg events: OnboardingEvent) = events.forEach(viewModel::onEvent)

    @Test
    fun `a blank name doesn't advance`() {
        send(OnboardingEvent.NameChange("  "), OnboardingEvent.Continue)
        assertEquals(OnboardingStep.NAME, viewModel.state.value.step)
    }

    @Test
    fun `creating trims names and never leaves the form stuck busy`() {
        send(
            OnboardingEvent.NameChange(" Dana "),
            OnboardingEvent.Continue,
            OnboardingEvent.ChooseCreate,
            OnboardingEvent.HouseholdNameChange(" Cohen "),
            OnboardingEvent.Create,
        )
        assertEquals(listOf("create(Dana, Cohen)"), repository.calls)
        assertFalse(viewModel.state.value.busy)
        assertEquals(null, viewModel.state.value.error)
    }

    @Test
    fun `offline create shows the offline error and allows retrying`() {
        repository.failure = OfflineException()
        send(OnboardingEvent.NameChange("Dana"), OnboardingEvent.HouseholdNameChange("Cohen"), OnboardingEvent.Create)
        assertEquals(OnboardingError.OFFLINE, viewModel.state.value.error)
        assertFalse(viewModel.state.value.busy)
    }

    @Test
    fun `typed codes are normalized before joining`() {
        send(OnboardingEvent.NameChange("Yoni"), OnboardingEvent.CodeChange("abcd-efgh-jkmn"), OnboardingEvent.Join)
        assertEquals(listOf("join(Yoni, ABCDEFGHJKMN)"), repository.calls)
    }

    @Test
    fun `garbage codes never reach the repository`() {
        send(OnboardingEvent.CodeChange("hello"), OnboardingEvent.Join)
        assertEquals(OnboardingError.INVALID_CODE, viewModel.state.value.error)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `expired invites are reported`() {
        repository.joinResult = JoinResult.EXPIRED
        send(OnboardingEvent.CodeChange("ABCDEFGHJKMN"), OnboardingEvent.Join)
        assertEquals(OnboardingError.EXPIRED, viewModel.state.value.error)
        assertFalse(viewModel.state.value.busy)
    }

    @Test
    fun `scanning a join link joins with its code`() {
        send(OnboardingEvent.NameChange("Yoni"), OnboardingEvent.Scanned("shopsync://join?code=ABCDEFGHJKMN"))
        assertEquals(listOf("join(Yoni, ABCDEFGHJKMN)"), repository.calls)
        assertEquals("ABCD-EFGH-JKMN", viewModel.state.value.code)
    }

    @Test
    fun `a link code skips the choice once the name is in`() {
        viewModel.prefillCode("ABCDEFGHJKMN")
        assertEquals(OnboardingStep.NAME, viewModel.state.value.step)
        send(OnboardingEvent.NameChange("Yoni"), OnboardingEvent.Continue)
        assertEquals(OnboardingStep.JOIN, viewModel.state.value.step)
    }

    @Test
    fun `a new episode starts over but keeps the name`() {
        repository.failure = OfflineException()
        send(OnboardingEvent.NameChange("Dana"), OnboardingEvent.Continue, OnboardingEvent.ChooseCreate)
        send(OnboardingEvent.HouseholdNameChange("Cohen"), OnboardingEvent.Create)
        viewModel.startEpisode(1)
        assertEquals(OnboardingState(displayName = "Dana"), viewModel.state.value)
    }

    @Test
    fun `the saved name is prefilled once and never overwrites typing`() {
        viewModel.prefillName("Dana")
        send(OnboardingEvent.NameChange("Dan"))
        viewModel.prefillName("Dana")
        assertEquals("Dan", viewModel.state.value.displayName)
    }
}
