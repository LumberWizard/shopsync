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
                    "members" to mapOf("b" to "yoni", "a" to "Dana", "bad" to 3),
                    "recoveryCode" to "AAAABBBBCCCCDDDD",
                ),
            )
        assertEquals("בית כהן", household?.name)
        assertEquals(listOf(Member("a", "Dana"), Member("b", "yoni")), household?.members)
        assertEquals("AAAABBBBCCCCDDDD", household?.recoveryCode)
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
    }

    @Test fun readsTheUserRecord() {
        assertEquals("h1", HouseholdSchema.user(mapOf("displayName" to "Dana", "householdId" to "h1")).householdId)
        assertNull(HouseholdSchema.user(null).displayName)
    }
}
