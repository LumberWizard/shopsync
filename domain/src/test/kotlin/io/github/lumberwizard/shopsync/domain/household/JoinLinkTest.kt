package io.github.lumberwizard.shopsync.domain.household

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JoinLinkTest {
    @Test fun `link round-trips`() {
        assertEquals("shopsync://join?code=7KQ2M9XD4T1B", JoinLink.build("7KQ2M9XD4T1B"))
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse(JoinLink.build("7KQ2M9XD4T1B")))
    }

    @Test fun `finds the code in a whole shared message`() {
        val message = "Join our ShopSync household!\nCode: 7KQ2-M9XD-4T1B\nshopsync://join?code=7KQ2M9XD4T1B"
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse(message))
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse("הצטרפו: 7KQ2-M9XD-4T1B"))
    }

    @Test fun `accepts a bare code and rejects anything else`() {
        assertEquals("AAAABBBBCCCCDDDD", JoinLink.parse("aaaa bbbb cccc dddd"))
        assertNull(JoinLink.parse("https://example.com/join?code=7KQ2M9XD4T1B&x"))
        assertNull(JoinLink.parse("shopsync://join?code=short"))
        assertNull(JoinLink.parse("hello"))
    }
}
