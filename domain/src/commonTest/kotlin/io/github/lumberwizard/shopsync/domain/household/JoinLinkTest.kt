package io.github.lumberwizard.shopsync.domain.household

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JoinLinkTest {
    @Test fun linkRoundTrips() {
        val link = JoinLink.build("7KQ2M9XD4T1B", "shopsync-dev.web.app")
        assertEquals("https://shopsync-dev.web.app/join?code=7KQ2M9XD4T1B", link)
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse(link))
    }

    @Test fun findsTheCodeInAWholeSharedMessage() {
        val message =
            "Join our ShopSync household!\nCode: 7KQ2-M9XD-4T1B\n" +
                "https://shopsync-dev.web.app/join?code=7KQ2M9XD4T1B"
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse(message))
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse("הצטרפו: 7KQ2-M9XD-4T1B"))
    }

    @Test fun readsOlderAppLinksAndExtraParameters() {
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse("shopsync://join?code=7KQ2M9XD4T1B"))
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse("https://shopsync-dev.web.app/join/?code=7kq2-m9xd-4t1b&utm=x"))
    }

    @Test fun acceptsABareCodeAndRejectsAnythingElse() {
        assertEquals("AAAABBBBCCCCDDDD", JoinLink.parse("aaaa bbbb cccc dddd"))
        assertNull(JoinLink.parse("https://shopsync-dev.web.app/join?code=short"))
        assertNull(JoinLink.parse("https://shopsync-dev.web.app/other?code=7KQ2M9XD4T1B"))
        assertNull(JoinLink.parse("hello"))
    }
}
