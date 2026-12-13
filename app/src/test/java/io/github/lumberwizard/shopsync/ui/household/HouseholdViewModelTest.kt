package io.github.lumberwizard.shopsync.ui.household

import io.github.lumberwizard.shopsync.data.OfflineException
import io.github.lumberwizard.shopsync.domain.household.Household
import io.github.lumberwizard.shopsync.domain.household.Member
import io.github.lumberwizard.shopsync.testing.FakeHouseholdRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HouseholdViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = FakeHouseholdRepository()
    private val viewModel = HouseholdViewModel(repository)
    private val yoni = Member("b", "Yoni")
    private val household = Household("h1", "Cohen", listOf(Member("a", "Dana"), yoni), "0123456789ABCDEF")

    private fun send(event: HouseholdEvent) = viewModel.onEvent(event, household)

    @Test
    fun `creating an invite shows it`() {
        send(HouseholdEvent.CreateInvite)
        assertEquals(repository.nextInvite, viewModel.state.value.invite)
    }

    @Test
    fun `destructive actions wait for confirmation`() {
        send(HouseholdEvent.Request(PendingConfirm.RemoveMember(yoni)))
        assertTrue(repository.calls.isEmpty())
        send(HouseholdEvent.Confirm)
        assertEquals(listOf("remove(h1, b)"), repository.calls)
        assertNull(viewModel.state.value.confirm)
    }

    @Test
    fun `dismissing cancels the action`() {
        send(HouseholdEvent.Request(PendingConfirm.Leave))
        send(HouseholdEvent.Dismiss)
        send(HouseholdEvent.Confirm)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `regenerating replaces the current recovery code`() {
        send(HouseholdEvent.Request(PendingConfirm.RegenerateRecovery))
        send(HouseholdEvent.Confirm)
        assertEquals(listOf("regenerate(h1)"), repository.calls)
    }

    @Test
    fun `showing the typed code makes the invite typable`() {
        send(HouseholdEvent.CreateInvite)
        send(HouseholdEvent.ShowTypedCode)
        assertEquals(listOf("createInvite(h1)", "makeTypable(ABCDEFGHJKMN)"), repository.calls)
        assertEquals(
            true,
            viewModel.state.value.invite
                ?.typable,
        )
    }

    @Test
    fun `failures are shown and clear the busy flag`() {
        repository.failure = OfflineException()
        send(HouseholdEvent.Request(PendingConfirm.Leave))
        send(HouseholdEvent.Confirm)
        assertEquals(HouseholdError.OFFLINE, viewModel.state.value.error)
        assertEquals(false, viewModel.state.value.busy)
    }
}
