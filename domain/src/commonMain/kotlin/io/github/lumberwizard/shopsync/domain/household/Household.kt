package io.github.lumberwizard.shopsync.domain.household

data class Member(
    val uid: String,
    val name: String,
)

data class Household(
    val id: String,
    val name: String,
    /** Sorted by name, case-insensitively. */
    val members: List<Member>,
    val recoveryCode: String,
)

/** The fields of `users/{uid}` the apps read. */
data class UserRecord(
    val displayName: String?,
    val householdId: String?,
)

/** An invite as stored; [expiresAtMillis] is null for the recovery code. */
data class InviteRecord(
    val householdId: String,
    val expiresAtMillis: Long?,
) {
    fun isExpired(nowMillis: Long): Boolean = expiresAtMillis != null && expiresAtMillis <= nowMillis
}
