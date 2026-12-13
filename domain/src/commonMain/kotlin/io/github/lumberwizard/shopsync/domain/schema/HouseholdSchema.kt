package io.github.lumberwizard.shopsync.domain.schema

import io.github.lumberwizard.shopsync.domain.household.Household
import io.github.lumberwizard.shopsync.domain.household.HouseholdKeyState
import io.github.lumberwizard.shopsync.domain.household.InviteRecord
import io.github.lumberwizard.shopsync.domain.household.Member
import io.github.lumberwizard.shopsync.domain.household.UserRecord

/**
 * Reads household documents. Each app hands over a document's data as a plain map, with timestamps already turned
 * into epoch milliseconds and sealed fields already opened (null where they couldn't be), so the parsing and its
 * defaults for missing or malformed fields are the same everywhere.
 */
object HouseholdSchema {
    fun user(data: Map<String, Any?>?): UserRecord =
        UserRecord(householdId = data?.get(UserFields.HOUSEHOLD_ID) as? String)

    /** Null when the document doesn't exist. */
    fun household(id: String, data: Map<String, Any?>?): Household? {
        if (data == null) return null
        val members =
            (data[HouseholdFields.MEMBERS] as? Map<*, *>)
                .orEmpty()
                .mapNotNull { (uid, name) -> (uid as? String)?.let { Member(it, (name as? String).orEmpty()) } }
                .sortedBy { it.name.lowercase() }
        return Household(
            id = id,
            name = (data[HouseholdFields.NAME] as? String).orEmpty(),
            members = members,
            recoveryCode = (data[HouseholdFields.RECOVERY_CODE] as? String).orEmpty(),
            keys = keyState(data),
        )
    }

    fun keyState(data: Map<String, Any?>): HouseholdKeyState =
        HouseholdKeyState(
            keyVersion = (data[HouseholdFields.KEY_VERSION] as? Number)?.toInt() ?: 0,
            keyChain =
                (data[HouseholdFields.KEY_CHAIN] as? Map<*, *>)
                    .orEmpty()
                    .entries
                    .mapNotNull { (version, sealed) ->
                        val v = (version as? String)?.toIntOrNull()
                        if (v != null && sealed is String) v to sealed else null
                    }.toMap(),
            recoveryId = (data[HouseholdFields.RECOVERY_ID] as? String).orEmpty(),
            memberKeys = stringMap(data[HouseholdFields.MEMBER_KEYS]),
            rotationNeeded = data[HouseholdFields.ROTATION_NEEDED] == true,
        )

    /** Null when the invite doesn't exist or is malformed. */
    fun invite(data: Map<String, Any?>?): InviteRecord? {
        val householdId = data?.get(InviteFields.HOUSEHOLD_ID) as? String ?: return null
        val expiresAt = (data[InviteFields.EXPIRES_AT] as? Number)?.toLong()
        return InviteRecord(householdId, expiresAt, data[InviteFields.WRAPPED_KEY] as? String)
    }

    private fun stringMap(value: Any?): Map<String, String> =
        (value as? Map<*, *>)
            .orEmpty()
            .entries
            .mapNotNull { (k, v) ->
                if (k is String && v is String) k to v else null
            }.toMap()
}
