package io.github.lumberwizard.shopsync.domain.schema

import io.github.lumberwizard.shopsync.domain.household.Household
import io.github.lumberwizard.shopsync.domain.household.InviteRecord
import io.github.lumberwizard.shopsync.domain.household.Member
import io.github.lumberwizard.shopsync.domain.household.UserRecord

/**
 * Reads household documents. Each app hands over a document's data as a plain map, with timestamps already turned
 * into epoch milliseconds, so the parsing (and its defaults for missing or malformed fields) is the same everywhere.
 */
object HouseholdSchema {
    fun user(data: Map<String, Any?>?): UserRecord =
        UserRecord(
            displayName = data?.get(UserFields.DISPLAY_NAME) as? String,
            householdId = data?.get(UserFields.HOUSEHOLD_ID) as? String,
        )

    /** Null when the document doesn't exist. */
    fun household(id: String, data: Map<String, Any?>?): Household? {
        if (data == null) return null
        val members =
            (data[HouseholdFields.MEMBERS] as? Map<*, *>)
                .orEmpty()
                .mapNotNull { (uid, name) -> if (uid is String && name is String) Member(uid, name) else null }
                .sortedBy { it.name.lowercase() }
        return Household(
            id = id,
            name = (data[HouseholdFields.NAME] as? String).orEmpty(),
            members = members,
            recoveryCode = (data[HouseholdFields.RECOVERY_CODE] as? String).orEmpty(),
        )
    }

    /** Null when the invite doesn't exist or is malformed. */
    fun invite(data: Map<String, Any?>?): InviteRecord? {
        val householdId = data?.get(InviteFields.HOUSEHOLD_ID) as? String ?: return null
        val expiresAt = (data[InviteFields.EXPIRES_AT] as? Number)?.toLong()
        return InviteRecord(householdId, expiresAt)
    }
}
