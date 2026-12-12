package io.github.lumberwizard.shopsync.ui

import io.github.lumberwizard.shopsync.testing.FakeHouseholdRepository
import io.github.lumberwizard.shopsync.testing.MainDispatcherRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val viewModel = AppViewModel(FakeHouseholdRepository())

    @Test
    fun `join links leave their code until it is taken`() {
        viewModel.onLink("shopsync://join?code=abcd-efgh-jkmn")
        assertEquals("ABCDEFGHJKMN", viewModel.joinCode.value)
        viewModel.consumeJoinCode()
        assertNull(viewModel.joinCode.value)
    }

    @Test
    fun `other links are ignored`() {
        viewModel.onLink(null)
        viewModel.onLink("https://example.com/")
        assertNull(viewModel.joinCode.value)
    }
}
