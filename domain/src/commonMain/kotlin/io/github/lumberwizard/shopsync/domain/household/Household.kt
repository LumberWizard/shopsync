package io.github.lumberwizard.shopsync.domain.household

data class Member(
    val uid: String,
    /** Empty while it can't be opened yet (see [Household.locked]). */
    val name: String,
)

/**
 * A household as the apps show it: sealed fields already opened. Fields this device can't open yet (it hasn't
 * received the current key) are empty, and [locked] is set.
 */
data class Household(
    val id: String,
    val name: String,
    /** Sorted by name, case-insensitively. */
    val members: List<Member>,
    val recoveryCode: String,
    val keys: HouseholdKeyState = HouseholdKeyState(),
    val locked: Boolean = false,
)

/** The household document's key fields; see HouseholdFields. */
data class HouseholdKeyState(
    /** 0 for a household from before encryption, which can't be used any more. */
    val keyVersion: Int = 0,
    /** Version → that version's key sealed under the next version's key. */
    val keyChain: Map<Int, String> = emptyMap(),
    val recoveryId: String = "",
    /** uid → the member device's public key. */
    val memberKeys: Map<String, String> = emptyMap(),
    val rotationNeeded: Boolean = false,
)

/** The fields of `users/{uid}` the apps read. */
data class UserRecord(
    val householdId: String?,
)

/** An invite as stored; [expiresAtMillis] is null for the recovery code. */
data class InviteRecord(
    val householdId: String,
    val expiresAtMillis: Long?,
    /** The household key sealed under the code's derived key; null for an invite shared only as a link. */
    val wrappedKey: String? = null,
) {
    fun isExpired(nowMillis: Long): Boolean = expiresAtMillis != null && expiresAtMillis <= nowMillis
}
