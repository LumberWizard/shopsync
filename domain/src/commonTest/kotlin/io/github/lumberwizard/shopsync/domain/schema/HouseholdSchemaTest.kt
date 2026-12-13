package io.github.lumberwizard.shopsync.domain.schema

import io.github.lumberwizard.shopsync.domain.household.Member
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HouseholdSchemaTest {
    @Test fun readsAHouseholdWithMembersSortedByName() {
        val household =
            HouseholdSchema.household(
                "h1",
                mapOf(
                    "name" to "בית כהן",
                    "memberIds" to listOf("b", "a"),
                    "members" to mapOf("b" to "yoni", "a" to "Dana", "locked" to null),
                    "recoveryCode" to "AAAABBBBCCCCDDDD",
                    "keyVersion" to 2L,
                    "keyChain" to mapOf("1" to "e1.2:x", "bad" to "y"),
                    "recoveryId" to "rid",
                    "memberKeys" to mapOf("a" to "pk"),
                    "rotationNeeded" to true,
                ),
            )
        assertEquals("בית כהן", household?.name)
        // A name that couldn't be opened shows as empty rather than hiding the member.
        assertEquals(listOf(Member("locked", ""), Member("a", "Dana"), Member("b", "yoni")), household?.members)
        assertEquals("AAAABBBBCCCCDDDD", household?.recoveryCode)
        val keys = household?.keys
        assertEquals(2, keys?.keyVersion)
        assertEquals(mapOf(1 to "e1.2:x"), keys?.keyChain)
        assertEquals("rid", keys?.recoveryId)
        assertEquals(mapOf("a" to "pk"), keys?.memberKeys)
        assertEquals(true, keys?.rotationNeeded)
    }

    @Test fun aHouseholdFromBeforeEncryptionHasNoKeyVersion() {
        assertEquals(0, HouseholdSchema.household("h", mapOf("name" to "x"))?.keys?.keyVersion)
    }

    @Test fun aMissingHouseholdIsNull() {
        assertNull(HouseholdSchema.household("h1", null))
    }

    @Test fun invitesExpireAtTheirTimeAndRecoveryCodesNever() {
        val invite = assertNotNull(HouseholdSchema.invite(mapOf("householdId" to "h1", "expiresAt" to 1_000L)))
        assertEquals("h1", invite.householdId)
        assertFalse(invite.isExpired(999))
        assertTrue(invite.isExpired(1_000))
        val recovery = assertNotNull(HouseholdSchema.invite(mapOf("householdId" to "h1", "expiresAt" to null)))
        assertFalse(recovery.isExpired(Long.MAX_VALUE))
        // JavaScript hands numbers over as doubles.
        assertEquals(5L, HouseholdSchema.invite(mapOf("householdId" to "h", "expiresAt" to 5.0))?.expiresAtMillis)
        assertNull(HouseholdSchema.invite(mapOf("expiresAt" to 5L)))
        val wrapped = HouseholdSchema.invite(mapOf("householdId" to "h", "wrappedKey" to "e1.1:w"))
        assertEquals("e1.1:w", wrapped?.wrappedKey)
    }

    @Test fun readsTheUserRecord() {
        assertEquals("h1", HouseholdSchema.user(mapOf("householdId" to "h1")).householdId)
        assertNull(HouseholdSchema.user(null).householdId)
    }
}
