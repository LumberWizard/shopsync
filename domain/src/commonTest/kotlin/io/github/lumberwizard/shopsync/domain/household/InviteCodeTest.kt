package io.github.lumberwizard.shopsync.domain.household

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InviteCodeTest {
    @Test fun generatedCodesHaveTheRightLengthAndAlphabet() {
        val random = Random(seed = 1)
        repeat(100) { _ ->
            val invite = InviteCode.newInvite(random)
            val recovery = InviteCode.newRecovery(random)
            assertEquals(InviteCode.INVITE_LENGTH, invite.length)
            assertEquals(InviteCode.RECOVERY_LENGTH, recovery.length)
            assertTrue((invite + recovery).all { it in InviteCode.ALPHABET })
            assertFalse(InviteCode.isRecovery(invite))
            assertTrue(InviteCode.isRecovery(recovery))
        }
    }

    @Test fun normalizeAcceptsFormattedLowercaseAndLookAlikeInput() {
        assertEquals("7KQ2M9XD4T1B", InviteCode.normalize("7kq2-m9xd-4t1b"))
        assertEquals("7KQ2M9XD4T1B", InviteCode.normalize(" 7KQ2 M9XD 4TIB "))
        assertEquals("0KQ2M9XD4T1B", InviteCode.normalize("OKQ2-M9XD-4TLB"))
    }

    @Test fun normalizeRejectsWrongLengthsAndCharacters() {
        assertNull(InviteCode.normalize("7KQ2-M9XD"))
        assertNull(InviteCode.normalize("7KQ2-M9XD-4T1U"))
        assertNull(InviteCode.normalize("7KQ2-M9XD-4T1!"))
        assertNull(InviteCode.normalize(""))
    }

    @Test fun formatGroupsByFour() {
        assertEquals("7KQ2-M9XD-4T1B", InviteCode.format("7KQ2M9XD4T1B"))
        assertEquals("AAAA-BBBB-CCCC-DDDD", InviteCode.format("AAAABBBBCCCCDDDD"))
    }
}
